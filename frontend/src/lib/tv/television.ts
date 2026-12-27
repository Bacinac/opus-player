import { readonly, writable } from 'svelte/store';
import { onBox } from './bridge';

const hasSources = writable(false);
export const configured = readonly(hasSources);

export type Source = {
	id: string;
	name: string;
	status: 'connected' | 'login' | 'failed';
	guide: boolean;
};

export type Section = 'live' | 'guide' | 'replay' | 'recordings' | 'vod' | 'favorites';
export type Channel = {
	index: number;
	name: string;
	kind: 'live' | 'recordings' | 'vod';
	starred: boolean;
	now: string;
	guide: boolean;
	replay: boolean;
};
export type Programme = { name: string; start: number; end: number; replay: boolean };

type Issue = '' | 'playlist' | 'guide' | 'noGuide' | 'invalid' | 'failed' | 'unavailable';
export type TvState = {
	sources: Source[];
	xplore?: boolean;
	a1Stars?: number[];
	defaultId: string;
	current: string;
	loading: boolean;
	revision: number;
	error: Issue;
	channels?: Channel[];
	schedule?: Programme[];
};
export type Command =
	| { action: 'state' | 'a1' }
	| { action: 'a1Section'; section: 'vod' | 'recordings' }
	| { action: 'a1Star'; type: 'CHANNEL'; asset: number }
	| { action: 'a1Play'; type: 'CHANNEL' | 'EVENT'; asset: number }
	| { action: 'add'; name: string; url: string; guide: string }
	| { action: 'default' | 'disconnect' | 'load'; id: string }
	| { action: 'list'; id: string; revision: number }
	| { action: 'schedule' | 'star' | 'play'; id: string; revision: number; index: number; start?: number };

export function available() {
	return typeof window !== 'undefined' && typeof window.opusTv?.television === 'function';
}

export function television(cmd: Command = { action: 'state' }): TvState {
	const response = onBox((box) => {
		const raw = box.television?.(JSON.stringify(cmd));
		return raw ? (JSON.parse(raw) as TvState) : null;
	});
	hasSources.set(Boolean(response?.sources.length));
	return response ?? {
		sources: [], current: '', revision: 0, defaultId: '', loading: false, error: 'unavailable'
	};
}

export function sections(channels: Channel[]): Section[] {
	const options: Section[] = [];
	if (channels.some((ch) => ch.kind === 'live')) options.push('live');
	if (channels.some((ch) => ch.guide)) options.push('guide');
	if (channels.some((ch) => ch.replay)) options.push('replay');
	if (channels.some((ch) => ch.kind === 'recordings')) options.push('recordings');
	if (channels.some((ch) => ch.kind === 'vod')) options.push('vod');
	if (channels.some((ch) => ch.starred)) options.push('favorites');
	return options;
}

export function inSection(ch: Channel, section: Section): boolean {
	if (section === 'favorites') return ch.starred;
	if (section === 'guide') return ch.guide;
	if (section === 'replay') return ch.replay;
	return ch.kind === section;
}

export function sorted(sources: Source[]) {
	return [...sources].sort((a, b) => a.name.localeCompare(b.name, 'hr'));
}

export function secureAddress(value: string) {
	try {
		const url = new URL(value);
		return url.protocol === 'https:' && !url.username && !url.password;
	} catch {
		return false;
	}
}
