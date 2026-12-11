"""
Arredonda à região (~1 km, 2 casas decimais) a localização das emergências já encerradas
e apaga as coordenadas das localizações compartilhadas no chat dessas emergências.

Por quê: desde a mudança em onEmergencyFinalized (functions/src/index.ts), isso acontece
assim que a emergência encerra; este script aplica o mesmo às emergências antigas, que
ainda guardam o ponto exato do GPS. As estatísticas por região (emergency_analytics) e o
export da pesquisa já usam granularidade igual ou maior, então nada muda para eles.

É seguro rodar de novo: o que já está arredondado fica como está. Emergências ativas não
são tocadas.

Pré-requisitos:
    pip install firebase-admin
    Credencial: scripts/firebase-adminsdk.json (fora do Git) ou, sem ela, o login do
    Google do terminal — no Cloud Shell funciona direto, sem criar chave.

Como usar (na raiz do repositório):
    python3 scripts/round_ended_emergencies.py           # só conta
    python3 scripts/round_ended_emergencies.py --apply   # pede confirmação e aplica
"""

import argparse
import os
import sys

try:
    import firebase_admin
    from firebase_admin import credentials, firestore
except ImportError:
    print("Erro: instale firebase-admin com:  pip install firebase-admin")
    sys.exit(1)

CREDENTIALS_PATH = "scripts/firebase-adminsdk.json"
PROJECT_ID = "afilaxy-app"
REGION_DECIMALS = 2  # mesmo valor de REGION_DECIMALS em functions/src/emergencyRules.ts
BATCH_LIMIT = 400


def is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def region(value):
    rounded = round(value, REGION_DECIMALS)
    return 0.0 if rounded == 0 else rounded


def emergency_update(data):
    """Campos a gravar para deixar a emergência só com a região, ou None se já está."""
    lat, lon = data.get("latitude"), data.get("longitude")
    if not (is_number(lat) and is_number(lon)):
        return None
    new_lat, new_lon = region(lat), region(lon)
    location = data.get("location")
    location_ok = (
        location is None
        or (getattr(location, "latitude", None) == new_lat
            and getattr(location, "longitude", None) == new_lon)
    )
    if new_lat == lat and new_lon == lon and location_ok:
        return None
    return {
        "latitude": new_lat,
        "longitude": new_lon,
        "location": firestore.GeoPoint(new_lat, new_lon),
    }


def commit_in_batches(db, updates):
    for i in range(0, len(updates), BATCH_LIMIT):
        batch = db.batch()
        for ref, update in updates[i:i + BATCH_LIMIT]:
            batch.update(ref, update)
        batch.commit()


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--apply", action="store_true", help="aplica (pede confirmação antes)")
    args = parser.parse_args()

    # Sem o arquivo de chave, usa o login do Google do terminal (Application Default
    # Credentials) — no Cloud Shell já vem pronto e dispensa criar chave de conta de serviço.
    if os.path.exists(CREDENTIALS_PATH):
        cred = credentials.Certificate(CREDENTIALS_PATH)
    else:
        cred = credentials.ApplicationDefault()
    firebase_admin.initialize_app(cred, {"projectId": PROJECT_ID})
    db = firestore.client()

    total = active = 0
    emergencies = []
    chat_locations = []
    for doc in db.collection("emergency_requests").stream():
        total += 1
        data = doc.to_dict() or {}
        if data.get("active") is True:
            active += 1
            continue
        update = emergency_update(data)
        if update:
            emergencies.append((doc.reference, update))
        messages = (db.collection("emergency_chats").document(doc.id).collection("messages")
                    .where(filter=firestore.FieldFilter("type", "==", "location")).stream())
        for msg in messages:
            m = msg.to_dict() or {}
            if "latitude" in m or "longitude" in m:
                chat_locations.append((msg.reference, {
                    "latitude": firestore.DELETE_FIELD,
                    "longitude": firestore.DELETE_FIELD,
                }))

    print(f"Emergências: {total} · ativas (não mexe): {active} · "
          f"encerradas a arredondar: {len(emergencies)} · "
          f"localizações no chat a apagar: {len(chat_locations)}")
    pending = len(emergencies) + len(chat_locations)
    if not pending or not args.apply:
        return

    word = f"ARREDONDAR {pending}"
    if input(f'Para confirmar, digite exatamente "{word}": ').strip() != word:
        print("Cancelado. Nada foi alterado.")
        return

    commit_in_batches(db, emergencies)
    commit_in_batches(db, chat_locations)
    print(f"Arredondadas: {len(emergencies)} · localizações do chat apagadas: {len(chat_locations)}")


if __name__ == "__main__":
    main()
