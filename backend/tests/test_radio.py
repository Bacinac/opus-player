import asyncio
from uuid import uuid4

import httpx
import pytest

from conftest import run
from opus import library, stations
from opus.api.routers import radio

FM = {"id": 13, "name": "FM", "logo": "/api/pictures/1/radio"}


@pytest.mark.parametrize(("title", "artist", "expected"), [
    (" Artist - One - Two ", "", ("One - Two", "Artist")),
    ("One - Two", "Artist", ("One - Two", "Artist")),
    ("Artist – One - Two", "Artist", ("One - Two", "Artist")),
    ("Artist — Song", "", ("Song", "Artist")),
    ("News", "", ("News", "")),
    ("fm", "", ("FM", "")),
    (" ", "", ("FM", "")),
    ("FM - Show", "", ("Show", "")),
])
def test_song(title, artist, expected):
    assert stations.song("FM", title, artist) == expected


def test_shared_lookup_never_blocks_the_dac_or_applies_late_art_to_another_song(monkeypatch):
    heard = []

    async def lookup(path, **params):
        heard.append(params["title"])
        if params["title"] == "Missing":
            return {"cover_url": None}
        if params["title"] == "Error":
            raise library.LibraryError("unavailable")
        return {"cover_url": "/api/pictures/2"}

    async def scenario():
        first = await stations.broadcast(FM, "Artist - Song")
        assert first["cover_url"] == FM["logo"]
        second = await stations.broadcast(FM, "Artist - Missing")
        assert second["cover_url"] == FM["logo"]
        car = await stations.broadcast(FM, "Song", "Artist", wait=True)
        assert car["cover_url"] == "/api/pictures/2"
        assert await stations.broadcast(FM, "Artist - Song") == car
        assert await stations.broadcast(FM, "Artist - Missing", wait=True) == second
        assert (await stations.broadcast(FM, "Artist - Error", wait=True))["cover_url"] == FM["logo"]
        assert heard == ["Song", "Missing", "Error"]

    monkeypatch.setattr(library, "get", lookup)
    run(scenario())


def test_relay_keeps_audio_intact_and_the_current_title_private_to_the_listener(monkeypatch):
    listener = uuid4()

    def metadata(title):
        data = f"StreamTitle='{title}';".encode()
        blocks = (len(data) + 15) // 16
        return bytes([blocks]) + data.ljust(16 * blocks, b"\0")

    class Stream(httpx.AsyncByteStream):
        async def __aiter__(self):
            for byte in b"abc" + metadata("Haustor - Šejn") + b"def\0ghi" + metadata("") + b"jkl":
                yield bytes([byte])

    def stream(request):
        assert request.headers["icy-metadata"] == "1"
        return httpx.Response(200, headers={"icy-metaint": "3"}, stream=Stream())

    async def listed(_):
        return FM

    async def cover(path, **params):
        assert params == {"title": "Šejn", "artist": "Haustor"}
        return {"cover_url": "/api/pictures/99"}

    async def current(key):
        return await radio.artwork(13, "", "", key)

    async def scenario():
        response = await radio.stream("https://example.invalid", "1", listener)
        assert "icy-metaint" not in response.headers
        audio = bytearray()
        async for part in response.body_iterator:
            audio.extend(part)
            if len(audio) == 4:
                assert (await current(listener))["artist"] == "Haustor"
                assert (await current(uuid4()))["title"] == "FM"
                await asyncio.sleep(0)
            if len(audio) == 9:
                assert (await current(listener))["cover_url"] == "/api/pictures/99"
            if len(audio) == 10:
                assert (await current(listener))["cover_url"] == FM["logo"]
        assert audio == b"abcdefghijkl"
        assert (13, listener) not in radio._listeners

    client = httpx.AsyncClient(transport=httpx.MockTransport(stream))
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kwargs: client)
    monkeypatch.setattr(stations, "by_address", listed)
    monkeypatch.setattr(stations, "by_id", listed)
    monkeypatch.setattr(library, "get", cover)
    run(scenario())
