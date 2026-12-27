"""Pass the guide through the Library. Only the box knows the account."""

from datetime import date

from fastapi import APIRouter, HTTPException, Query

from opus import library

router = APIRouter(prefix="/tv/a1")


async def _guide(resource: str, **params):
    try:
        return await library.get(f"/video/television/a1/{resource}", **params)
    except library.NotInLibrary as exc:
        raise HTTPException(404, "Unknown channel or date") from exc
    except library.LibraryError as exc:
        raise HTTPException(502, "The A1 programme guide is unavailable") from exc


@router.get("/channels")
async def channels():
    return await _guide("channels")


@router.get("/now")
async def now(page: int = Query(ge=0, le=60)):
    return await _guide("now", page=page)


@router.get("/schedule")
async def schedule(channel: int = Query(gt=0), day: date = Query()):
    return await _guide("schedule", channel=channel, day=day.isoformat())
