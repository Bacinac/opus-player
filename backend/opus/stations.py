"""The Library's radio stations, as the player plays them."""

import asyncio
import logging
import re
import time
from collections import OrderedDict

from opus import library

log = logging.getLogger(__name__)

# the list changes when somebody adds a station, and the DAC and the house ask
# what is on every two seconds
_kept: tuple[float, list[dict]] = (0.0, [])
_KEPT_FOR = 60


async def listed() -> list[dict]:
    """Every station, in the Library's order. Raises library.LibraryError."""
    global _kept
    at, kept = _kept
    if kept and time.monotonic() - at < _KEPT_FOR:
        return kept
    found = (await library.get("/music/radio/stations"))["stations"]
    _kept = (time.monotonic(), found)
    return found


async def by_address(url: str) -> dict | None:
    return next((s for s in await listed() if s["url"] == url), None)


async def by_id(station_id: int) -> dict | None:
    return next((s for s in await listed() if s["id"] == station_id), None)


def song(station: str, title: str, artist: str) -> tuple[str, str]:
    title, artist = title.strip(), artist.strip()
    if not title or title.casefold() == station.casefold():
        return station, ""
    parts = re.split(r"\s+[-–—]\s+", title, maxsplit=1)
    if len(parts) == 2 and (not artist or artist.casefold() == parts[0].casefold()):
        artist, title = parts
    return title, "" if artist.casefold() == station.casefold() else artist


# The DAC, the house and several screens may ask on the same beat. Share the
# in-flight request too, including a confirmed miss, without delaying MPD polls.
_covers: OrderedDict[tuple[int, str, str], asyncio.Task[tuple[float, str | None]]] = OrderedDict()


async def _cover(station_id: int, artist: str, title: str) -> tuple[float, str | None]:
    try:
        async with asyncio.timeout(8):
            found = await library.get(f"/music/radio/stations/{station_id}/artwork",
                                      artist=artist, title=title)
            return time.monotonic() + 600, found["cover_url"]
    except (library.LibraryError, TimeoutError) as exc:
        log.warning("Radio artwork for station %s failed: %r", station_id, exc)
        return time.monotonic() + 15, None


async def _picture(key: tuple[int, str, str], wait: bool) -> str | None:
    job = _covers.get(key)
    if not job or job.cancelled() or (job.done() and job.result()[0] <= time.monotonic()):
        if len(_covers) >= 64:
            old = next((k for k, task in _covers.items() if task.done()), None)
            if old is None:
                log.warning("Too many concurrent radio cover requests")
                return None
            del _covers[old]
        job = _covers[key] = asyncio.create_task(_cover(*key))
    _covers.move_to_end(key)
    if not wait and not job.done():
        return None
    _, picture = await asyncio.shield(job)
    return picture


async def broadcast(station: dict, title: str, artist: str = "", *, wait: bool = False) -> dict:
    title, artist = song(station["name"], title, artist)
    cover = None
    if artist and len(artist) <= 160 and len(title) <= 240:
        cover = await _picture((station["id"], artist, title), wait)
    return {"station_id": station["id"], "album": station["name"], "title": title,
            "artist": artist, "cover_url": cover or station["logo"]}
