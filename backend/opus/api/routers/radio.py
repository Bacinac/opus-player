"""Stations, which are the one thing to listen to that has no file.

The list is the Library's, like everything else that exists to be listened to.
What stays here is the one thing a list cannot do: carry a stream somebody else
keeps alive to a screen that may not open it for itself.
"""

import asyncio
import ipaddress
import re
import socket
from urllib.parse import urlencode
from uuid import UUID

import httpx
from fastapi import APIRouter, Header, HTTPException, Query
from fastapi.responses import StreamingResponse

from opus import library, stations

router = APIRouter()


async def _asked(found):
    try:
        return await found
    except library.LibraryError as exc:
        raise HTTPException(502, str(exc)) from exc


def play_url(url: str) -> str:
    """Where a client opens a station: its own address when that is https, the
    relay below when it is not, because neither a page served over https nor an
    Android app will open plain http."""
    if url.startswith("https://"):
        return url
    return f"/api/radio/stream?{urlencode({'u': url})}"


def station_card(s: dict) -> dict:
    return {
        "kind": "station",
        "id": s["id"],
        "title": s["name"],
        "subtitle": " · ".join(part for part in (s.get("frequency"), s["genre"], s["country"]) if part),
        "image": s["logo"],
        "backdrop": None,
        "state": None,
        "overview": "",
        "url": s["url"],
        "play_url": play_url(s["url"]),
        # a station's picture is its logo, which is square the way a sleeve is
        "square": True,
    }


@router.get("/radio/stations")
async def every_station():
    """Every station. Not one profile's: the list is the house's, and the
    house's automation asks for it with no profile picked."""
    return {"stations": [station_card(s) for s in await _asked(stations.listed())]}


@router.get("/radio/stations/{station_id}")
async def station(station_id: int):
    """One station, as the list draws it. The car asks for it by the id it
    remembered when it comes back up in the middle of playing one."""
    found = await _asked(stations.by_id(station_id))
    if found is None:
        raise HTTPException(404, "no such station")
    return station_card(found)


_listeners: dict[tuple[int, UUID], "Broadcast"] = {}


class Broadcast:
    title = ""

    async def audio(self, chunks, interval: int):
        # ICY interleaves one length byte and N * 16 metadata bytes after
        # every interval of audio. HTTP chunk boundaries are unrelated.
        left = interval
        need = 0
        block = bytearray()
        async for chunk in chunks:
            at = 0
            while at < len(chunk):
                if left:
                    size = min(left, len(chunk) - at)
                    yield chunk[at:at + size]
                    left -= size
                    at += size
                elif not need:
                    need = chunk[at] * 16
                    at += 1
                    if not need:
                        left = interval
                else:
                    size = min(need, len(chunk) - at)
                    block.extend(chunk[at:at + size])
                    at += size
                    need -= size
                    if not need:
                        match = re.search(rb"StreamTitle='(.*?)';", block, re.I)
                        if match:
                            try:
                                self.title = match[1].decode()
                            except UnicodeDecodeError:
                                self.title = match[1].decode("latin-1")
                        block.clear()
                        left = interval


@router.get("/radio/stream")
async def stream(u: str = Query(...), icy_metadata: str | None = Header(None, alias="Icy-MetaData"),
                 listener: UUID | None = None):
    """A station the page is not allowed to open for itself.

    Some are served over plain http and the player is not: a browser refuses to
    open them from a page that is, and an Android app refuses cleartext
    altogether. The bytes come through here instead.

    Only a station the Library lists — a route that fetches what it is told is
    an open proxy — and a redirect is followed only to a public
    address, so a listed station cannot hand the relay a machine in the house."""
    listed = await _asked(stations.by_address(u))
    if listed is None:
        raise HTTPException(400, "not a station the library lists")

    asked = httpx.URL(u)

    async def public(request: httpx.Request) -> None:
        if request.url == asked:
            return
        if request.url.scheme not in ("http", "https") or request.url.userinfo:
            raise httpx.ConnectError(f"the station redirected to {request.url.scheme}://{request.url.host}",
                                     request=request)
        port = request.url.port or (443 if request.url.scheme == "https" else 80)
        try:
            found = await asyncio.get_running_loop().getaddrinfo(
                request.url.host, port, type=socket.SOCK_STREAM)
        except OSError as exc:
            raise httpx.ConnectError(f"{request.url.host} does not resolve: {exc}", request=request) from exc
        if not all(ipaddress.ip_address(sockaddr[0].partition("%")[0]).is_global for *_, sockaddr in found):
            raise httpx.ConnectError(f"{request.url.host} is not a public address", request=request)

    client = httpx.AsyncClient(timeout=httpx.Timeout(15, read=None), follow_redirects=True,
                               max_redirects=3, event_hooks={"request": [public]})
    try:
        headers = {"Icy-MetaData": "1"} if listener or icy_metadata == "1" else {}
        upstream = await client.send(client.build_request("GET", u, headers=headers), stream=True)
    except httpx.HTTPError as exc:
        await client.aclose()
        raise HTTPException(502, f"the station could not be reached: {exc}") from exc
    if upstream.status_code >= 400:
        await upstream.aclose()
        await client.aclose()
        raise HTTPException(502, f"the station answered {upstream.status_code}")

    async def pour():
        key = (listed["id"], listener) if listener else None
        live = Broadcast()
        try:
            chunks = upstream.aiter_raw()
            interval = upstream.headers.get("icy-metaint", "")
            if key and re.fullmatch(r"[0-9]{1,9}", interval) and int(interval):
                _listeners[key] = live
                chunks = live.audio(chunks, int(interval))
            async for chunk in chunks:
                yield chunk
        finally:
            if key and _listeners.get(key) is live:
                del _listeners[key]
            await upstream.aclose()
            await client.aclose()

    response_headers = {"Cache-Control": "no-store", "Vary": "Icy-MetaData"}
    if icy_metadata == "1" and not listener:
        for key in ("icy-metaint", "icy-name", "icy-genre", "icy-br", "icy-url", "icy-pub"):
            if key in upstream.headers:
                response_headers[key] = upstream.headers[key]
    return StreamingResponse(
        pour(),
        media_type=upstream.headers.get("content-type", "audio/mpeg"),
        headers=response_headers,
    )


@router.get("/radio/stations/{station_id}/artwork")
async def artwork(station_id: int, artist: str = Query("", max_length=4096),
                  title: str = Query("", max_length=4096), listener: UUID | None = None):
    found = await _asked(stations.by_id(station_id))
    if found is None:
        raise HTTPException(404, "no such station")
    if listener:
        live = _listeners.get((station_id, listener))
        title, artist = (live.title if live else ""), ""
    return await _asked(stations.broadcast(found, title, artist, wait=listener is None))
