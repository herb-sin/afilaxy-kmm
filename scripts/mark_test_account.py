"""
Marca (ou desmarca) contas de teste em users/{uid}.testAccount, para que testes não se
misturem com uso real nas exportações de pesquisa e nas contagens.

Por quê: pedidos de ajuda, check-ins e ACT feitos em testes ficam no mesmo banco que os
dados reais, sem nada que os diferencie. Com a marca, export_ml_dataset.py ignora a conta
inteira (e tudo o que ela gravou). Só o Admin SDK grava esse campo: as regras do Firestore
impedem o app de criar, apagar ou alterar a marca.

Pré-requisitos:
    pip install firebase-admin
    Credencial: scripts/firebase-adminsdk.json (fora do Git) ou, sem ela, o login do
    Google do terminal — no Cloud Shell funciona direto, sem criar chave.

Como usar (na raiz do repositório):
    python3 scripts/mark_test_account.py --list                    # mostra as contas marcadas
    python3 scripts/mark_test_account.py email1@x.com email2@y.com # marca como teste
    python3 scripts/mark_test_account.py --unmark email1@x.com     # tira a marca
"""

import argparse
import os
import sys

try:
    import firebase_admin
    from firebase_admin import auth, credentials, firestore
except ImportError:
    print("Erro: instale firebase-admin com:  pip install firebase-admin")
    sys.exit(1)

CREDENTIALS_PATH = "scripts/firebase-adminsdk.json"
PROJECT_ID = "afilaxy-app"
FIELD = "testAccount"


def list_marked(db):
    try:
        from google.cloud.firestore_v1.base_query import FieldFilter
        query = db.collection("users").where(filter=FieldFilter(FIELD, "==", True))
    except ImportError:
        query = db.collection("users").where(FIELD, "==", True)
    docs = list(query.stream())
    print(f"Contas marcadas como teste: {len(docs)}")
    for doc in docs:
        try:
            email = auth.get_user(doc.id).email or "(sem e-mail)"
        except auth.UserNotFoundError:
            email = "(sem conta de login)"
        print(f"  {doc.id}  {email}")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("emails", nargs="*", help="e-mails das contas")
    parser.add_argument("--unmark", action="store_true", help="tira a marca em vez de pôr")
    parser.add_argument("--list", action="store_true", help="lista as contas marcadas")
    args = parser.parse_args()

    if not args.list and not args.emails:
        parser.print_help()
        return

    # Sem o arquivo de chave, usa o login do Google do terminal (Application Default
    # Credentials) — no Cloud Shell já vem pronto e dispensa criar chave de conta de serviço.
    if os.path.exists(CREDENTIALS_PATH):
        cred = credentials.Certificate(CREDENTIALS_PATH)
    else:
        cred = credentials.ApplicationDefault()
    firebase_admin.initialize_app(cred, {"projectId": PROJECT_ID})
    db = firestore.client()

    for email in args.emails:
        try:
            uid = auth.get_user_by_email(email.strip()).uid
        except auth.UserNotFoundError:
            print(f"✗ {email}: nenhuma conta com esse e-mail")
            continue
        ref = db.collection("users").document(uid)
        if args.unmark:
            ref.set({FIELD: firestore.DELETE_FIELD, f"{FIELD}At": firestore.DELETE_FIELD}, merge=True)
            print(f"✔ {email}: marca de teste removida")
        else:
            ref.set({FIELD: True, f"{FIELD}At": firestore.SERVER_TIMESTAMP}, merge=True)
            print(f"✔ {email}: marcada como conta de teste")

    if args.list:
        list_marked(db)


if __name__ == "__main__":
    main()
