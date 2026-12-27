import { describe, expect, it } from 'vitest';
import { days, shown, tune, type Broadcast } from './xplore';

describe('A1 on the television', () => {
	const station = { id: 2, name: 'Channel' };
	const event: Broadcast = { id: 9001, channel: 2, name: 'Show', description: '', start: 850, end: 1000 };

	it('passes the programme id for catch-up and the channel id for live TV', () => {
		expect([station, { ...station, id: 3 }, station].map((s) => tune(s))).toEqual([2, 3, 2].map((asset) =>
			({ action: 'a1Play', type: 'CHANNEL', asset })));
		expect(tune(station, event)).toEqual({ action: 'a1Play', type: 'EVENT', asset: 9001 });
		expect(() => tune(station, { ...event, channel: 3 })).toThrow();
		expect(() => tune({ ...station, id: Infinity })).toThrow();
	});

	it('orders replay by latest start, including a running show and excluding expired events', () => {
		const next = { ...event, id: 9002, start: 1000, end: 1120 };
		const old = { ...event, start: 1000 - 7 * 86400 - 1, end: 20 };
		const list = [old, event, next];
		expect(shown(list, 1000, true)).toEqual([next, event]);
		expect(shown(list, 1000, false)).toEqual([next]);
		expect(shown(list, 999, true)).toEqual([event, old]);
	});

	it('uses Croatian calendar days across midnight and both clock changes', () => {
		const autumn = Date.parse('2026-10-24T22:30:00Z') / 1000;
		expect(days(autumn, false).slice(0, 3)).toEqual(['2026-10-25', '2026-10-26', '2026-10-27']);
		expect(days(Date.parse('2026-03-29T22:10:00Z') / 1000, true).slice(0, 3))
			.toEqual(['2026-03-30', '2026-03-29', '2026-03-28']);
	});
});
