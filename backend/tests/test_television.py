import asyncio
from datetime import date

import pytest
from fastapi import HTTPException

from opus import library
from opus.api.routers import television


def test_television_asks_library_for_metadata_only(monkeypatch):
    async def get(path, **params):
        return path, params

    monkeypatch.setattr(library, "get", get)
    base = "/video/television/a1/"
    assert asyncio.run(television.channels()) == (base + "channels", {})
    assert asyncio.run(television.now(2)) == (base + "now", {"page": 2})
    assert asyncio.run(television.schedule(42, date(2026, 8, 24))) == (
        base + "schedule", {"channel": 42, "day": "2026-08-24"})


@pytest.mark.parametrize(("problem", "status"), [(library.LibraryError, 502), (library.NotInLibrary, 404)])
def test_guide_failure_is_explicit(monkeypatch, problem, status):
    async def get(path, **params):
        raise problem("internal details")

    monkeypatch.setattr(library, "get", get)
    with pytest.raises(HTTPException) as exc:
        asyncio.run(television.channels())
    assert exc.value.status_code == status
    assert "internal" not in exc.value.detail
