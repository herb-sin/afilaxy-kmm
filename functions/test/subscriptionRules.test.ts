import { test } from 'node:test';
import * as assert from 'node:assert/strict';
import { isSubscriptionExpired, subscriptionUpdateFields } from '../src/subscriptionRules';

const NOW = 1_800_000_000_000;

test('isSubscriptionExpired: só plano ativo com validade no passado', () => {
    assert.equal(isSubscriptionExpired({ subscriptionPlan: 'PARTNER', subscriptionExpiry: NOW - 1 }, NOW), true);
    assert.equal(isSubscriptionExpired({ subscriptionPlan: 'PARTNER', subscriptionExpiry: NOW + 1 }, NOW), false);
    assert.equal(isSubscriptionExpired({ subscriptionPlan: 'NONE', subscriptionExpiry: 0 }, NOW), false);
});

test('isSubscriptionExpired: sem validade numérica não tira o plano', () => {
    assert.equal(isSubscriptionExpired({ subscriptionPlan: 'PARTNER' }, NOW), false);
    assert.equal(isSubscriptionExpired({ subscriptionPlan: 'PARTNER', subscriptionExpiry: null }, NOW), false);
    assert.equal(isSubscriptionExpired(undefined, NOW), false);
});

test('subscriptionUpdateFields: assinatura em dia devolve o plano', () => {
    const expected = { subscriptionExpiry: NOW, subscriptionPlan: 'PARTNER' };
    assert.deepEqual(subscriptionUpdateFields('active', NOW), expected);
    assert.deepEqual(subscriptionUpdateFields('trialing', NOW), expected);
});

test('subscriptionUpdateFields: pagamento pendente ou cancelada não devolve o plano', () => {
    for (const status of ['past_due', 'unpaid', 'incomplete', 'canceled']) {
        assert.deepEqual(subscriptionUpdateFields(status, NOW), { subscriptionExpiry: NOW });
    }
});
