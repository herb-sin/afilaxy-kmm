// Regras puras da notificação de pedidos de ajuda, separadas do index.ts para ter testes
// (test/emergencyRules.test.ts) sem Firestore nem emulador.
import * as geofireCommon from 'geofire-common';

// Pedido que chega ao servidor mais de 10 min depois de vencer (expiresAt, relógio do
// aparelho) veio da fila offline do Firestore: a crise já passou. A folga cobre relógio
// atrasado — e o pedido continua sendo gravado, só não dispara notificações.
export const STALE_EMERGENCY_MARGIN_MS = 10 * 60_000;

// 250 m — ajudante a pé chega em ~3 minutos.
export const HELPER_RADIUS_KM = 0.25;

// Duas casas decimais ≈ 1,1 km de latitude: o bairro, não o endereço. Ao encerrar a
// emergência o ponto exato já não ajuda ninguém, então fica só a região.
export const REGION_DECIMALS = 2;

// Coordenada arredondada à região, ou null se o valor não for um número válido.
export function roundToRegion(value: unknown): number | null {
    if (typeof value !== 'number' || !Number.isFinite(value)) return null;
    const factor = 10 ** REGION_DECIMALS;
    const rounded = Math.round(value * factor) / factor;
    return rounded === 0 ? 0 : rounded; // evita -0
}

// O perfil (users) guarda alguma posição? Não deveria: ver onUserLocationUpdate.
export function hasStoredPosition(user: Record<string, any> | undefined): boolean {
    return ['latitude', 'longitude', 'geohash', 'locationUpdatedAt'].some((f) => user?.[f] != null);
}

// Primeiro nome, sem espaços extras e com tamanho limitado (o nome vem do cliente).
export function firstName(name: unknown, fallback: string): string {
    const first = typeof name === 'string' ? name.trim().split(/\s+/)[0] : '';
    return first ? first.slice(0, 30) : fallback;
}

export type NotificationBlock = 'inactive' | 'stale' | null;

/**
 * Motivo para NÃO notificar ajudantes, ou null quando o pedido deve ser avisado.
 * - inactive: o documento relido já não está ativo (o app cancelou o pedido, por exemplo
 *   depois de desistir sem conexão, e o cancelamento chegou logo após a criação);
 * - stale: chegou da fila offline depois de vencido (app fechado antes de cancelar).
 */
export function notificationBlockReason(
    current: { active?: unknown } | undefined,
    expiresAt: unknown,
    nowMs: number,
): NotificationBlock {
    if (!current || current.active !== true) return 'inactive';
    if (typeof expiresAt === 'number' && nowMs > expiresAt + STALE_EMERGENCY_MARGIN_MS) return 'stale';
    return null;
}

export interface HelperCandidate {
    id: string;
    data: { latitude?: unknown; longitude?: unknown; [key: string]: unknown };
}

export interface NearbyHelper {
    id: string;
    distance: number;
    [key: string]: unknown;
}

/**
 * Filtra os ajudantes vindos das consultas por geohash (que são aproximadas): remove
 * repetidos, sem coordenadas, o próprio solicitante e quem está fora do raio exato.
 */
export function selectNearbyHelpers(
    candidates: HelperCandidate[],
    center: [number, number],
    requesterId: string,
    radiusKm: number = HELPER_RADIUS_KM,
): NearbyHelper[] {
    const seen = new Set<string>();
    const nearby: NearbyHelper[] = [];
    for (const { id, data } of candidates) {
        if (seen.has(id)) continue;
        seen.add(id);
        if (typeof data.latitude !== 'number' || typeof data.longitude !== 'number') continue;
        // Um aparelho nunca deve receber o próprio pedido, mesmo registrado como ajudante.
        if (id === requesterId) continue;
        const distance = geofireCommon.distanceBetween([data.latitude, data.longitude], center);
        if (distance <= radiusKm) nearby.push({ ...data, id, distance });
    }
    return nearby;
}
