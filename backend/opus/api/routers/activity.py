"""Who is playing what right now, what each of it costs the box, and what the
Library next door is busy with."""

import asyncio
import datetime

from fastapi import APIRouter, Depends
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from opus import library, playback
from opus.api.routers.play import KINDS
from opus.cards import episode_card, movie_card, track_card
from opus.db import get_session
from opus.api.routers.users import profile_key
from opus.models import Progress, User

router = APIRouter()

# a film reports its position every 15 s and a record every minute, so a row
# quieter than this is somebody who stopped
PLAYING_WITHIN = datetime.timedelta(seconds=90)


async def _cards(rows: list[Progress]) -> dict[tuple[str, int], dict]:
    """The same card the continue row draws, for each thing being played."""
    async def by_ids(path: str, kind: str) -> dict[int, dict]:
        ids = sorted({r.item_id for r in rows if r.kind == kind})
        if not ids:
            return {}
        found = await library.get(path, ids=",".join(map(str, ids)))
        return {row["id"]: row for row in found}

    films = sorted({r.item_id for r in rows if r.kind == "movie"})
    movies, episodes, tracks = await asyncio.gather(
        asyncio.gather(*(library.unless_gone(library.get(f"/video/movies/{i}")) for i in films)),
        by_ids("/video/episodes", "episode"), by_ids("/music/tracks", "track"))
    cards = {("movie", m["id"]): movie_card(m) for m in movies if m is not None}
    cards.update({("episode", i): episode_card(e) for i, e in episodes.items()})
    cards.update({("track", i): track_card(t) for i, t in tracks.items()})
    return cards


@router.get("/activity")
async def activity(session: AsyncSession = Depends(get_session)):
    since = datetime.datetime.now(datetime.UTC) - PLAYING_WITHIN
    found = (await session.execute(
        select(Progress, User).join(User, User.id == Progress.user_id)
        .where(Progress.updated_at >= since, Progress.kind.in_(KINDS))
        .order_by(Progress.updated_at.desc()))).all()
    rows = [row for row, _ in found]
    processes = playback.in_flight(kind=None)
    try:
        cards, unnamed = await _cards(rows), ""
    except library.LibraryError as exc:
        cards, unnamed = {}, str(exc)
    claimed: set[int] = set()
    playing = []
    for row, who in found:
        what = f"{row.kind}:{row.item_id}"
        mine = [p for p in processes if p["what"] == what and p["pid"] not in claimed]
        claimed.update(p["pid"] for p in mine)
        playing.append({
            "user": profile_key(who), "card": cards.get((row.kind, row.item_id)),
            "surface": row.surface, "position_s": row.position_s,
            "duration_s": row.duration_s, "updated_at": row.updated_at.isoformat(),
            "mode": mine[0]["doing"] if mine else "direct",
            "cpu_pct": sum(p["cpu_pct"] or 0 for p in mine) if mine else None,
            "rss_mb": sum(p["rss_mb"] or 0 for p in mine) if mine else None,
        })
    try:
        beside = await library.get("/activity")
        trouble = ""
    except library.LibraryError as exc:
        beside, trouble = None, str(exc)
    return {
        "playing": playing,
        "unclaimed": [p for p in processes if p["pid"] not in claimed],
        "transcodes": playback.running(), "limit": playback.MAX_CONCURRENT,
        "gpu": playback.render_node(), **playback.host_load(),
        "library": beside, "library_trouble": trouble, "unnamed": unnamed,
    }
