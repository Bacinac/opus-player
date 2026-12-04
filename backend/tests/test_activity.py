from datetime import UTC, datetime
from types import SimpleNamespace

from conftest import run
from opus import library, playback
from opus.api.routers import activity
from opus.models import Progress, User

NOW = datetime(2026, 12, 4, 20, 0, tzinfo=UTC)


class Rows:
    def __init__(self, rows):
        self.rows = rows

    async def execute(self, _statement):
        return SimpleNamespace(all=lambda: [(row, User(person=f"p{row.user_id}"))
                                            for row in self.rows])


def test_each_player_is_named_and_carries_the_cost_of_their_stream(monkeypatch):
    async def get(path, **params):
        if path == "/video/movies/1":
            return {"id": 1, "title": "Tito i ja", "year": 1992}
        if path == "/video/movies/2":
            raise library.NotInLibrary(path)
        if path == "/music/tracks":
            return [{"id": 5, "title": "Balkan", "artist": "Azra", "album": "Ravno do dna"}]
        if path == "/activity":
            return {"passes": [{"name": "scan"}]}
        raise AssertionError(path)

    monkeypatch.setattr(library, "get", get)
    monkeypatch.setattr(playback, "in_flight", lambda kind="transcode": [
        {"pid": 7, "doing": "transcode", "what": "movie:1", "cpu_pct": 180, "rss_mb": 300},
        {"pid": 8, "doing": "remux", "what": "episode:9", "cpu_pct": 4, "rss_mb": 40},
    ])
    rows = [
        Progress(user_id=1, kind="movie", item_id=1, position_s=60.0, surface="tv", updated_at=NOW),
        Progress(user_id=2, kind="track", item_id=5, position_s=20.0, surface="mobile",
                 updated_at=NOW),
        Progress(user_id=3, kind="movie", item_id=2, position_s=5.0, surface="", updated_at=NOW),
    ]
    said = run(activity.activity(session=Rows(rows)))

    film, song, gone = said["playing"]
    assert film["user"] == "p1"
    assert film["card"]["title"] == "Tito i ja" and film["mode"] == "transcode"
    assert film["cpu_pct"] == 180 and film["rss_mb"] == 300
    assert song["card"]["artist"] == "Azra" and song["mode"] == "direct"
    assert song["cpu_pct"] is None
    assert gone["card"] is None
    assert [p["pid"] for p in said["unclaimed"]] == [8]
    assert said["library"] == {"passes": [{"name": "scan"}]} and said["library_trouble"] == ""


def test_a_library_that_does_not_answer_is_said(monkeypatch):
    async def get(path, **params):
        raise library.LibraryError("library /activity failed: refused")

    monkeypatch.setattr(library, "get", get)
    monkeypatch.setattr(playback, "in_flight", lambda kind="transcode": [])
    said = run(activity.activity(session=Rows([])))
    assert said["library"] is None and "refused" in said["library_trouble"]
