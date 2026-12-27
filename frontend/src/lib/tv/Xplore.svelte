<script lang="ts">
	import { onMount, tick } from 'svelte';
	import { t, formatTime, formatDate } from '#lib/i18n/index.js';
	import { request } from '#lib/kit/index.js';
	import { onBack } from '#lib/keep/back.svelte.js';
	import Choose from '#lib/tvui/Choose.svelte';
	import Press from '#lib/tvui/Press.svelte';
	import Ledger from '#lib/tvui/Ledger.svelte';
	import { days, shown, tune, type Lineup, type Broadcast, type Station } from './xplore';
	import type { Section, Command } from './television';

	let { stars, opening, launch, toggle }: {
		stars: number[];
		opening: boolean;
		launch: (command: Command) => Promise<void>;
		toggle: (channel: number) => void;
	} = $props();

	type Listings = {
		now: Record<string, string>;
		upcoming?: Record<string, Pick<Broadcast, 'start' | 'name'>[]>;
	};

	let root: HTMLElement;
	let section = $state<Section>('live');
	let lineup = $state.raw<Lineup>();
	let selected = $state<Station>();
	let at = $state<number>();
	let clock = $state(Date.now() / 1000);
	let guide = $state.raw<Listings>({ now: {} });
	let reviewing = $state(false);
	let day = $state('');
	let schedule = $state.raw<Broadcast[]>([]);
	let issue = $state(false);
	let missing = $state(false);
	let loading = $state(true);
	let generation = 0;
	let pending: ReturnType<typeof setTimeout> | undefined;
	let page = -1;
	let nowRequest = 0;
	let all = $derived(lineup?.channels ?? []);
	let favorite = $derived(all.filter((station) => stars.includes(station.id)));
	let stations = $derived(section === 'favorites' ? favorite : all);
	let sections = $derived<Section[]>(favorite.length
		? ['live', 'guide', 'replay', 'favorites'] : ['live', 'guide', 'replay']);
	let replay = $derived(selected ? reviewing : section === 'replay');
	let dates = $derived(days(clock, replay));
	let shows = $derived(shown(schedule, clock, replay));

	function focusList(id?: number) {
		void tick().then(() => {
			const list = root?.querySelector('.ledger');
			const button = list?.querySelector<HTMLButtonElement>(`[data-key="${id}"]`) ??
				list?.querySelector<HTMLButtonElement>('button');
			button?.focus();
		});
	}

	function across(event: KeyboardEvent) {
		if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey ||
			(event.key !== 'ArrowRight' && event.key !== 'ArrowLeft')) return;
		const button = event.target;
		if (!(button instanceof HTMLButtonElement)) return;
		const ledger = button.closest('.ledger');
		if (!ledger) return;
		const actions = [...ledger.querySelectorAll<HTMLButtonElement>('.aside button:not(:disabled)')];
		const index = actions.indexOf(button);
		const target = event.key === 'ArrowRight'
			? actions[index + 1]
			: index === 0 ? ledger.querySelector<HTMLButtonElement>('.lines button.at') : actions[index - 1];
		if (!target) return;
		event.preventDefault();
		target.focus();
	}

	function updateNow(station: Station, force = false) {
		if (!lineup) return;
		const size = lineup.group;
		const index = all.findIndex((one) => one.id === station.id);
		const group = Math.floor(index / size);
		if (group < 0 || (!force && page === group)) return;
		page = group;
		const requestId = ++nowRequest;
		clearTimeout(pending);
		pending = setTimeout(async () => {
			const data = await request<Listings>(
				`/api/tv/a1/now?page=${group}`, {}, { failed: () => {} }
			);
			if (requestId !== nowRequest) return;
			missing = !data;
			if (!data) page = -1;
			const now = force ? {} : { ...guide.now };
			const upcoming = force ? {} : { ...guide.upcoming };
			for (const item of all.slice(group * size, (group + 1) * size)) {
				now[item.id] = data?.now[item.id] ?? '';
				upcoming[item.id] = data?.upcoming?.[item.id] ?? [];
			}
			guide = { now, upcoming };
		}, 160);
	}

	async function load() {
		const id = ++generation;
		loading = true;
		issue = false;
		const data = await request<Lineup>('/api/tv/a1/channels', {}, { failed: () => {} });
		if (id !== generation) return;
		loading = false;
		if (!data?.channels.length || !Number.isInteger(data.group) || data.group < 1) {
			issue = true;
			await tick();
			if (document.activeElement === document.body) root?.querySelector<HTMLButtonElement>('[data-retry]')?.focus();
			return;
		}
		lineup = data;
		updateNow(data.channels[0], true);
		if (document.activeElement === document.body) focusList();
	}

	function select(key: string) {
		const next = sections.find((part) => part === key);
		if (!next) return;
		section = next;
		focusList(at);
	}

	async function inspect(station: Station, date?: string, catchUp = replay) {
		const id = ++generation;
		at = station.id;
		reviewing = catchUp;
		selected = station;
		day = date ?? days(clock, catchUp)[0];
		schedule = [];
		issue = false;
		loading = true;
		const data = await request<{ schedule: Broadcast[] }>(
			`/api/tv/a1/schedule?channel=${station.id}&day=${day}`, {}, { failed: () => {} }
		);
		if (id !== generation) return;
		clock = Date.now() / 1000;
		loading = false;
		issue = !data;
		schedule = data?.schedule ?? [];
		if (shows.length) focusList();
		else void tick().then(() => root?.querySelector<HTMLButtonElement>('.day button')?.focus());
	}

	function back() {
		if (!selected) return false;
		generation++;
		loading = issue = false;
		selected = undefined;
		focusList(at);
		return true;
	}

	function refresh() {
		if (document.hidden) return;
		clock = Date.now() / 1000;
		if (selected && !dates.includes(day)) void inspect(selected);
		if (selected) return;
		if (!lineup) {
			if (!loading && issue) void load();
			return;
		}
		const station = stations.find((one) => one.id === at) ?? stations[0];
		if (station) updateNow(station, true);
	}

	onMount(() => {
		const panel = root;
		panel.addEventListener('keydown', across);
		void load();
		const timer = setInterval(refresh, 60000);
		document.addEventListener('visibilitychange', refresh);
		return () => {
			generation++;
			nowRequest++;
			panel.removeEventListener('keydown', across);
			clearInterval(timer);
			clearTimeout(pending);
			document.removeEventListener('visibilitychange', refresh);
		};
	});

	$effect(() => onBack(back, () => !!selected));
</script>

<section class="xplore" bind:this={root}>
	{#if selected}
		<div class="guide-head">
			<Press onclick={back}>{t('common.back')}</Press>
			<h2>{selected.name}</h2>
			<div class="day">
				<Choose said={t('television.day')} chosen={[day]}
					options={dates.map((key, index) => ({ key, label: index ? formatDate(key + 'T12:00:00Z') : t('television.today') }))}
					onpick={(key) => selected && inspect(selected, key)} />
			</div>
		</div>
	{:else}
		<div class="guide-head" data-lands={loading || undefined}>
			<Choose as="row" chosen={[section]}
				options={sections.map((key) => ({ key, label: t(`television.${key}`) }))} onpick={select} />
			<Press tone="pill" disabled={opening} onclick={() => launch({ action: 'a1Section', section: 'vod' })}>{t('television.vod')}</Press>
			<Press tone="pill" disabled={opening} onclick={() => launch({ action: 'a1Section', section: 'recordings' })}>{t('television.recordings')}</Press>
			<Press tone="bare" disabled={opening} onclick={() => launch({ action: 'a1' })}>A1 Web</Press>
		</div>
	{/if}
	{#if loading}
		<p role="status">{t('television.loading')}</p>
	{:else if issue}
		<p role="alert">{t(selected ? 'television.guideError' : 'television.channelsError')}</p>
		<Press data-retry onclick={() => selected ? inspect(selected, day) : load()}>{t('television.refresh')}</Press>
	{:else if selected}
		{#if !shows.length}
			<p role="status">{t('television.emptyDay')}</p>
		{:else}
			{@const station = selected}
			<Ledger items={shows} key={(event) => event.id}
				onpick={(event) => launch(tune(station, event))}>
				{#snippet line(event)}
					<span class="lead">{formatTime(new Date(event.start * 1000))}</span>
					<span class="main">{event.name}</span>
				{/snippet}
				{#snippet aside(event)}
					<span class="time">{formatDate(new Date(event.start * 1000).toISOString())} · {formatTime(new Date(event.start * 1000))} – {formatTime(new Date(event.end * 1000))}</span>
					<h2>{event.name}</h2>
					<div class="actions">
						{#if event.start <= clock && event.end > clock}
							<Press tone="go" disabled={opening} onclick={() => launch(tune(station))}>{t('television.live')}</Press>
						{/if}
						<Press disabled={opening} onclick={() => launch(tune(station, event))}>{t('television.open')} · A1</Press>
					</div>
					{#if event.description}<p class="said">{event.description}</p>{/if}
				{/snippet}
			</Ledger>
		{/if}
	{:else}
		<div data-lands>
			<Ledger items={stations} key={(station) => station.id} {at}
				onat={(station) => { at = station.id; updateNow(station); }}
				onpick={(station) => section === 'guide' || replay ? inspect(station) : launch(tune(station))}>
				{#snippet line(station)}
					<span class="main">{station.name}<span class="programme">{guide.now[station.id] ?? ''}</span></span>
					{#if stars.includes(station.id)}<span class="star" aria-hidden="true">★</span>{/if}
				{/snippet}
				{#snippet aside(station)}
					<h2>{station.name}</h2>
					{#if missing}
						<p role="alert">{t('television.nowError')}</p>
					{:else if guide.now[station.id]}
						<p class="current">{guide.now[station.id]}</p>
					{/if}
					<div class="actions">
						<Press onclick={() => inspect(station, undefined, false)}>{t('television.guide')}</Press>
						<Press onclick={() => inspect(station, undefined, true)}>{t('television.replay')}</Press>
						<Press tone="go" disabled={opening} onclick={() => launch(tune(station))}>{t('television.live')}</Press>
						<Press tone="key" label={t(stars.includes(station.id) ? 'television.unstar' : 'television.star')}
							onclick={() => {
								if (section === 'favorites' && favorite.length === 1) section = 'live';
								toggle(station.id);
								focusList(station.id);
							}}><span class:star={stars.includes(station.id)}>{stars.includes(station.id) ? '★' : '☆'}</span></Press>
					</div>
					{#if missing}
						<Press onclick={() => updateNow(station, true)}>{t('television.refresh')}</Press>
					{:else}
						{#each guide.upcoming?.[station.id] ?? [] as show}
							<p class="next"><span class="time">{formatTime(new Date(show.start * 1000))}</span>{show.name}</p>
						{/each}
					{/if}
				{/snippet}
			</Ledger>
		</div>
	{/if}
</section>

<style>
	.guide-head, .actions { display: flex; align-items: center; flex-wrap: wrap; gap: .75rem; }
	.guide-head { margin-bottom: 1.2rem; }
	.actions { margin: .25rem 0; gap: .55rem; }
	.actions :global(button:not(.key)) { padding-inline: .8rem; }
	.programme, .next, .current, h2 { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
	.programme { display: block; min-height: 1.3em; font-weight: normal; color: var(--muted); font-size: var(--fs-s); }
	.next, .current, [role="alert"] { margin: 0; }
	.next .time { margin-right: .8rem; font-variant-numeric: tabular-nums; }
	h2 { font-size: var(--fs-l); margin: .25rem 0; }
	.time { color: var(--muted); font-size: var(--fs-s); }
	.star { color: var(--accent); }
	[role="alert"] { color: var(--danger); }
</style>
