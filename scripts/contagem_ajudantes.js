// Contagem agregada (somente leitura) do Modo Ajudante no Firestore do Afilaxy.
// Imprime apenas totais: nenhum nome, e-mail, ID ou coordenada sai na tela.
// Rodar no Cloud Shell (projeto afilaxy-app): node contagem_ajudantes.js
//
// Como o app registra o Modo Ajudante (verificado no código em 28/11/2026):
// - users.isHelper é gravado como false no cadastro e nunca vira true → não serve.
// - helpers/{uid} existe só enquanto o modo está ligado; é apagado ao desligar.
// - users.latitude/longitude hoje só são gravados por activateHelper (commit 5eb7872, 19/04/2026),
//   mas versões anteriores também gravavam latitude em users; em 28/11/2026 o helper mais antigo
//   tinha lastUpdate de 27/03/2026. Contas apagadas não deixam rastro.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'afilaxy-app' });
const db = getFirestore();

const n = async (q) => (await q.count().get()).data().count;

(async () => {
  const users = db.collection('users');
  const helpers = db.collection('helpers');

  // Quem aceitou ao menos um pedido de ajuda (conta IDs distintos sem imprimi-los)
  const aceitos = await db.collection('emergency_requests').where('helperId', '!=', null).get();
  const ajudantesQueAceitaram = new Set(aceitos.docs.map((d) => d.get('helperId'))).size;
  const resolvidosComAjudante = aceitos.docs.filter((d) => d.get('status') === 'resolved').length;

  const out = {
    'Usuários (users)': await n(users),
    'Já ativaram o Modo Ajudante (users com latitude)': await n(users.where('latitude', '!=', null)),
    'Modo Ajudante ligado agora (helpers)': await n(helpers),
    'Modo Ajudante ligado agora com isActive=true': await n(helpers.where('isActive', '==', true)),
    'Pedidos de ajuda no total': await n(db.collection('emergency_requests')),
    'Pedidos aceitos por um ajudante': aceitos.size,
    'Pedidos aceitos e resolvidos': resolvidosComAjudante,
    'Ajudantes distintos que aceitaram ≥1 pedido': ajudantesQueAceitaram,
    'users.isHelper == true (esperado 0; campo não é atualizado)': await n(users.where('isHelper', '==', true)),
  };
  console.table(out);
})().catch((e) => { console.error('ERRO:', e.message); process.exit(1); });
