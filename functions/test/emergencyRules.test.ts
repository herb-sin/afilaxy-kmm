// Roda com: npm test (compila em lib-test/ e usa o node:test, sem dependências extras)
import { test } from 'node:test';
import * as assert from 'node:assert/strict';
import {
    firstName,
    hasStoredPosition,
    notificationBlockReason,
    roundToRegion,
    selectNearbyHelpers,
    STALE_EMERGENCY_MARGIN_MS,
} from '../src/emergencyRules';

// Maceió, Ponta Verde. 0.001° de latitude ≈ 111 m.
const CENTER: [number, number] = [-9.6658, -35.7120];
const NOW = 1_800_000_000_000;

test('firstName: só o primeiro nome, aparado e com no máximo 30 caracteres', () => {
    assert.equal(firstName('  Maria   da Silva ', 'X'), 'Maria');
    assert.equal(firstName('A'.repeat(40), 'X'), 'A'.repeat(30));
    assert.equal(firstName('', 'Helper'), 'Helper');
    assert.equal(firstName(undefined, 'Helper'), 'Helper');
    assert.equal(firstName(42, ''), '');
});

test('notificationBlockReason: pedido ativo e no prazo notifica', () => {
    assert.equal(notificationBlockReason({ active: true }, NOW + 60_000, NOW), null);
    assert.equal(notificationBlockReason({ active: true }, undefined, NOW), null);
});

test('notificationBlockReason: pedido já cancelado ou apagado não notifica', () => {
    assert.equal(notificationBlockReason({ active: false }, NOW + 60_000, NOW), 'inactive');
    assert.equal(notificationBlockReason({}, NOW + 60_000, NOW), 'inactive');
    assert.equal(notificationBlockReason(undefined, NOW + 60_000, NOW), 'inactive');
    assert.equal(notificationBlockReason({ active: 'true' }, NOW + 60_000, NOW), 'inactive');
});

test('notificationBlockReason: vencido além da folga não notifica; dentro da folga notifica', () => {
    const expiresAt = NOW - STALE_EMERGENCY_MARGIN_MS;
    assert.equal(notificationBlockReason({ active: true }, expiresAt, NOW), null);
    assert.equal(notificationBlockReason({ active: true }, expiresAt - 1, NOW), 'stale');
});

test('selectNearbyHelpers: mantém só quem está no raio, sem repetir e sem o solicitante', () => {
    const near = { latitude: CENTER[0] + 0.001, longitude: CENTER[1] };   // ~111 m
    const far = { latitude: CENTER[0] + 0.003, longitude: CENTER[1] };    // ~333 m
    const result = selectNearbyHelpers(
        [
            { id: 'perto', data: near },
            { id: 'perto', data: near },                                  // outra consulta de geohash
            { id: 'longe', data: far },
            { id: 'solicitante', data: { latitude: CENTER[0], longitude: CENTER[1] } },
            { id: 'sem-coordenadas', data: { latitude: null, longitude: null } },
            { id: 'coordenada-texto', data: { latitude: '-9.66', longitude: '-35.71' } },
        ],
        CENTER,
        'solicitante',
    );
    assert.deepEqual(result.map((h) => h.id), ['perto']);
    assert.ok(result[0].distance > 0.1 && result[0].distance < 0.12);
});

test('roundToRegion: duas casas decimais (~1 km) e null para valor inválido', () => {
    assert.equal(roundToRegion(-9.66583), -9.67);
    assert.equal(roundToRegion(-35.71204), -35.71);
    assert.equal(roundToRegion(-23.5505), -23.55);
    assert.equal(roundToRegion(roundToRegion(-9.66583)), -9.67);   // reaplicar não muda
    assert.ok(Object.is(roundToRegion(-0.001), 0));                // sem -0
    assert.equal(roundToRegion(null), null);
    assert.equal(roundToRegion('-9.66'), null);
    assert.equal(roundToRegion(Number.NaN), null);
});

test('hasStoredPosition: acusa qualquer campo de posição, inclusive coordenada zero', () => {
    assert.equal(hasStoredPosition({ latitude: -9.666, longitude: -35.712 }), true);
    assert.equal(hasStoredPosition({ latitude: 0 }), true);
    assert.equal(hasStoredPosition({ geohash: '7nkx' }), true);
});

test('hasStoredPosition: perfil já limpo não dispara nova limpeza', () => {
    assert.equal(hasStoredPosition({ name: 'Maria', helperModeUsed: true }), false);
    assert.equal(hasStoredPosition({ latitude: null, longitude: null }), false);
    assert.equal(hasStoredPosition(undefined), false);
});
