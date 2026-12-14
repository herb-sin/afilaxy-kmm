// Regras puras das assinaturas, separadas de index.ts para poderem ser testadas.

/**
 * Plano ativo com a validade vencida? Sem validade numérica não dá para afirmar que venceu,
 * então o plano fica como está.
 */
export function isSubscriptionExpired(
    professional: { subscriptionPlan?: unknown; subscriptionExpiry?: unknown } | undefined,
    now: number,
): boolean {
    const plan = professional?.subscriptionPlan;
    const expiry = professional?.subscriptionExpiry;
    return typeof plan === 'string' && plan !== 'NONE'
        && typeof expiry === 'number' && expiry < now;
}

/**
 * Campos a gravar quando o Stripe avisa que a assinatura mudou. Assinatura em dia devolve o
 * plano: checkExpiredSubscriptions pode tê-lo tirado entre o vencimento e a confirmação do
 * pagamento. Nos demais estados só a validade acompanha (o plano sai no cancelamento).
 */
export function subscriptionUpdateFields(
    status: string,
    periodEndMs: number,
): { subscriptionExpiry: number; subscriptionPlan?: 'PARTNER' } {
    return status === 'active' || status === 'trialing'
        ? { subscriptionExpiry: periodEndMs, subscriptionPlan: 'PARTNER' }
        : { subscriptionExpiry: periodEndMs };
}
