<script lang="ts">
	// The machine and the house: room left on the disks, who lives here and what
	// each of them asked for, and the plumbing that says how DIDA is reached and
	// how the sound is wired.
	//
	// None of it is a preference. It is what somebody maintains, which is a
	// different job from watching a film, and it is why this is a page of its own
	// rather than the bottom half of somebody's settings — a member reading their
	// own two answers has no business being shown the roster and the wiring, and
	// showing them made the account that maintains the install look like a person
	// with unusually many opinions.

	import { goto } from '$app/navigation';
	import { duration, formatBytes, formatNumber, t, type MessageKey } from '#lib/i18n/index.js';
	import {
		Button,
		Card,
		Heading,
		Meter,
		Notice,
		SaveBar,
		SettingField,
		SettingsDraft,
		Stats,
		Tag,
		request,
		type Stat
	} from '#lib/kit/index.js';
	import {
		episodeCode,
		me,
		Tokens
	} from '#lib/opus/index.js';
	import type { Profile, Volume } from '#lib/keep/types.js';
	import Portrait from '#lib/tvui/Portrait.svelte';
	import Wants from '#lib/parts/Wants.svelte';
	import Wiring, { type Wired } from '#lib/parts/Wiring.svelte';

	type Card = {
		kind: string;
		title: string;
		subtitle?: string | number | null;
		season_number?: number;
		number?: number;
	};
	type Playing = {
		user: string;
		card: Card | null;
		surface: string;
		position_s: number;
		duration_s: number | null;
		mode: string;
		cpu_pct: number | null;
		rss_mb: number | null;
	};
	type Process = { pid: number; doing: string; cpu_pct: number | null; rss_mb: number | null };
	type Activity = {
		playing: Playing[];
		unclaimed: Process[];
		transcodes: number;
		limit: number;
		load?: number[];
		cores?: number;
		library: {
			passes: { name: string; done: number | null; total: number | null }[];
			photos: string;
			downloads: { music: number; video: number };
			load: number[];
			cores: number;
		} | null;
		library_trouble: string;
		unnamed: string;
	};

	let people = $state<Profile[]>([]);
	let activity = $state<Activity | null>(null);
	let plumbing = $state(false);
	let volumes = $state<Volume[]>([]);
	const form = new SettingsDraft();

	// what the audio settings can point at, asked of DIDA in the house's own
	// words — a device is picked by its name, never typed by its designation
	type Choice = { value: string; label: string };
	type CastOptions = { media: Choice[]; sources: string[]; boxes: Choice[] };
	let castOpts = $state<CastOptions | null>(null);
	let castProblem = $state('');

	const ENTITY_KEYS = new Set([
		'audio_output_stereo',
		'audio_output_multi',
		'audio_volume_entity',
		'audio_amp_entity'
	]);
	const SOURCE_KEYS = new Set(['audio_amp_source']);

	async function loadCastOptions() {
		castProblem = '';
		castOpts = await request<CastOptions>('/api/cast/options', {}, {
			failed: (detail) => (castProblem = detail)
		});
	}

	function choicesFor(key: string): Choice[] | undefined {
		if (!castOpts) return undefined;
		if (ENTITY_KEYS.has(key)) return castOpts.media;
		if (SOURCE_KEYS.has(key)) return castOpts.sources.map((s) => ({ value: s, label: s }));
		if (key === 'tv_box') return castOpts.boxes;
		// the house's own devices only: our screen and our DAC lead the list, and
		// the house cannot wake either of them
		if (key === 'tv_box_entity') return castOpts.media.filter((c) => c.value !== 'tv' && c.value !== 'dac');
		return undefined;
	}

	const groups = $derived([...new Set(form.settings.map((f) => f.group))]);

	let wiring = $state<{ sources: string[]; boxes: Wired[] } | null>(null);

	async function load() {
		const [list, disks, wired] = await Promise.all([
			request<Profile[]>('/api/users'),
			request<{ volumes?: Volume[] }>('/api/storage'),
			request<{ sources: string[]; boxes: Wired[] }>('/api/cast/boxes'),
			form.load()
		]);
		people = list ?? [];
		volumes = disks?.volumes ?? [];
		wiring = wired;
	}

	async function loadActivity() {
		activity = await request<Activity>('/api/activity');
	}

	function load1(load: number[] | undefined, cores: number | undefined): string {
		return load?.length ? `${formatNumber(load[0])} / ${formatNumber(cores ?? 0)}` : '—';
	}

	const stats = $derived<Stat[]>(
		activity
			? [
					{ label: t('activity.playerLoad'), value: load1(activity.load, activity.cores) },
					{
						label: t('play.transcodes'),
						value: `${formatNumber(activity.transcodes)} / ${formatNumber(activity.limit)}`,
						tone: activity.transcodes >= activity.limit ? 'warn' : undefined
					},
					{
						label: t('activity.libraryLoad'),
						value: load1(activity.library?.load, activity.library?.cores)
					},
					{
						label: t('activity.downloads'),
						value: activity.library
							? formatNumber(activity.library.downloads.music + activity.library.downloads.video)
							: '—'
					}
				]
			: []
	);

	function named(card: Card | null): string {
		if (!card) return '—';
		if (card.kind === 'episode' && card.season_number != null && card.number != null)
			return `${card.title} · ${episodeCode(card.season_number, card.number)}`;
		return card.subtitle ? `${card.title} · ${card.subtitle}` : card.title;
	}

	function mode(doing: string): string {
		return t(`activity.mode.${doing}` as MessageKey);
	}

	function cost(cpu: number | null, rss: number | null): string {
		return cpu == null ? '' : `${formatNumber(cpu)} % cpu · ${formatNumber(rss ?? 0)} MB`;
	}

	$effect(() => {
		if (!me.admin) return;
		loadActivity();
		const beat = setInterval(loadActivity, 5000);
		return () => clearInterval(beat);
	});

	// The door already refuses everything behind this page; the address is what
	// is left, and an address that draws an empty frame is worse than one that
	// takes you back where you came from. A television is inside as a box and is
	// nobody, which is a no here as well.
	$effect(() => {
		if (me.open && !me.admin) {
			goto('/settings', { replace: true });
			return;
		}
		if (me.admin) load();
	});
</script>

{#if me.admin}
	<section>
		<a href="/settings">← {t('settings.title')}</a>
	</section>

	{#if volumes.length}
		<section>
			<Heading label={t('settings.storage')} />
			<div class="disks">
				{#each volumes as v (v.path)}
					<Meter
						label={v.holds.map((h) => t(`storage.${h}` as MessageKey)).join(' · ')}
						used={v.used}
						total={v.total}
						note={t('settings.storageFree', { free: formatBytes(v.free), path: v.path })}
					/>
				{/each}
			</div>
		</section>
	{/if}

	{#if activity}
		<section>
			<Heading label={t('settings.activity')} />
			<Stats {stats} />
			{#if activity.library_trouble}
				<Notice tone="err">{t('activity.libraryDown', { detail: activity.library_trouble })}</Notice>
			{/if}
			{#if activity.unnamed}
				<Notice tone="err">{activity.unnamed}</Notice>
			{/if}
			<ul class="playing">
				{#each activity.playing as row, i (i)}
					{@const who = people.find((p) => p.key === row.user)}
					<li>
						<Portrait rung="mark" hue={who?.colour || undefined} name={who?.name ?? row.user} />
						<span class="name">{who?.name ?? row.user}</span>
						<span class="what">{named(row.card)}</span>
						<span class="muted">
							{row.surface ? t(`surface.${row.surface}` as MessageKey) : ''}
							{row.duration_s ? ` · ${duration(row.position_s)} / ${duration(row.duration_s)}` : ''}
						</span>
						<Tag tone={row.mode === 'transcode' ? 'warn' : 'fact'}>{mode(row.mode)}</Tag>
						<span class="cost">{cost(row.cpu_pct, row.rss_mb)}</span>
					</li>
				{:else}
					<li class="muted">{t('activity.nobody')}</li>
				{/each}
				{#each activity.unclaimed as proc (proc.pid)}
					<li>
						<span></span>
						<span class="name">{t('activity.unclaimed')}</span>
						<span class="what"></span>
						<span></span>
						<Tag tone={proc.doing === 'transcode' ? 'warn' : 'fact'}>{mode(proc.doing)}</Tag>
						<span class="cost">{cost(proc.cpu_pct, proc.rss_mb)}</span>
					</li>
				{/each}
			</ul>
			{#if activity.library}
				<Heading label={t('activity.background')} />
				{#if activity.library.photos}
					<p>{t('activity.photos', { step: activity.library.photos })}</p>
				{/if}
				<div class="disks">
					{#each activity.library.passes as pass (pass.name)}
						{#if pass.total}
							<Meter label={pass.name} used={pass.done ?? 0} total={pass.total} bytes={false} />
						{:else}
							<p>{pass.name}</p>
						{/if}
					{/each}
				</div>
				{#if !activity.library.photos && !activity.library.passes.length}
					<p class="muted">{t('activity.idle')}</p>
				{/if}
			{/if}
		</section>
	{/if}

	<section>
		<Heading label={t('settings.profiles')} />
		<ul>
			{#each people as who (who.key)}
				<li>
					<Portrait rung="mark" hue={who.colour || undefined} name={who.name} />
					<span class="name">{who.name}</span>

					<div class="rows">
						<Wants {who} onchanged={load} />
					</div>
				</li>
			{/each}
		</ul>
	</section>

	{#if wiring?.boxes.length}
		<section>
			<Heading label={t('settings.boxes')} />
			<p class="muted">{t('settings.boxesHint')}</p>
			<Wiring sources={wiring.sources} boxes={wiring.boxes} onchanged={load} />
		</section>
	{/if}

	<section>
		<Button
			onclick={() => {
				plumbing = !plumbing;
				if (plumbing && !castOpts) loadCastOptions();
			}}
		>
			{plumbing ? t('settings.hidePlumbing') : t('settings.showPlumbing')}
		</Button>
	</section>

	{#if plumbing}
		<form
			class="plumbing"
			onsubmit={(event) => {
				event.preventDefault();
				form.save();
			}}
		>
			{#each groups as group (group)}
				<Card title={t(`settings.group.${group}` as MessageKey)}>
					<p class="muted">{t(`settings.hint.${group}` as MessageKey)}</p>
					{#if group === 'audio' && castProblem}
						<p class="muted">{t('settings.didaDown', { detail: castProblem })}</p>
					{/if}
					<div class="fields">
						{#each form.of(group) as setting (setting.key)}
							<SettingField
								{setting}
								bind:value={form.draft[setting.key]}
								choices={choicesFor(setting.key)}
							/>
						{/each}
					</div>
				</Card>
			{/each}
			<Card title={t('account.token')}>
				<Tokens />
			</Card>
			<SaveBar dirty={form.dirty} saving={form.saving} />
		</form>
	{/if}
{/if}

<style>
	/* the same rhythm every other page has: a small label over its own block,
	   no ground of its own, nothing boxed */
	section {
		margin: 0 0 1.8rem;
		max-width: 52rem;
	}
	ul {
		list-style: none;
		margin: 0 0 0.9rem;
		padding: 0;
		display: grid;
		gap: 0.7rem;
	}
	/* a person is a block, not a line: their name across the top and the four
	   answers they gave underneath, which is what fits on a television. No box
	   around it — nothing on any other page is boxed. */
	li {
		display: grid;
		grid-template-columns: auto 1fr auto auto;
		align-items: center;
		gap: 0.5rem 0.7rem;
		padding: 0.2rem 0 1rem;
		border-bottom: 1px solid color-mix(in srgb, var(--border) 40%, transparent);
	}
	.rows {
		grid-column: 1 / -1;
		margin-top: 0.3rem;
	}

	.name {
		flex: 1;
	}
	.playing li {
		grid-template-columns: auto auto 1fr auto auto auto;
		padding-bottom: 0.6rem;
	}
	.cost {
		font-variant-numeric: tabular-nums;
	}

	.plumbing {
		display: grid;
		gap: 1rem;
		max-width: 52rem;
	}
</style>
