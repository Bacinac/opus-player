import type { Command } from './television';

export type Station = { id: number; name: string };
export type Broadcast = Station & { start: number; end: number; channel: number; description: string };
export type Lineup = { channels: Station[]; group: number };

const calendar = new Intl.DateTimeFormat('sv-SE', {
	timeZone: 'Europe/Zagreb', year: 'numeric', month: '2-digit', day: '2-digit'
});

export function days(now: number, replay: boolean) {
	const today = calendar.format(new Date(now * 1000));
	const base = Date.parse(today + 'T12:00:00Z');
	return Array.from({ length: 8 }, (_, offset) => {
		const date = new Date(base + (replay ? -offset : offset) * 86400000);
		return date.toISOString().slice(0, 10);
	});
}

export function shown(entries: Broadcast[], at: number, replay: boolean) {
	const visible = entries.filter((entry) => replay
		? entry.start <= at && entry.start >= at - 7 * 86400
		: entry.end > at);
	return replay ? visible.reverse() : visible;
}

export function tune(channel: Station, event?: Broadcast): Command {
	if (event && event.channel !== channel.id) throw new Error('Unrelated programme');
	const asset = event?.id ?? channel.id;
	if (!Number.isSafeInteger(asset) || asset <= 0) throw new Error('Invalid programme ID');
	return { action: 'a1Play', type: event ? 'EVENT' : 'CHANNEL', asset };
}
