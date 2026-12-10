import logging

import pytest
from fastapi import HTTPException

from opus import auth
from opus.api.routers import app as app_router

from conftest import BOX_TOKEN, person_cookie, request, run


@pytest.fixture(autouse=True)
def quota(monkeypatch):
    monkeypatch.setattr(app_router, "_quota", app_router._Quota())
    return app_router._quota


def report() -> app_router.PlaybackReport:
    return app_router.PlaybackReport(
        app="biz.boskovic.opus.player", version="v0.1.472", device="NVIDIA SHIELD / Android 11",
        url="https://opus.example/api/play/episode/3171/stream",
        events=["+0ms open at 0.0s", "+4100ms no picture drawn for 4000ms while the sound plays"],
    )


def test_a_box_that_was_let_in_is_heard(house, caplog):
    caplog.set_level(logging.WARNING)
    run(app_router.playback_report(report(), request({auth.DEVICE_COOKIE: BOX_TOKEN})))
    assert "reported by Dnevni boravak for https://opus.example/api/play/episode/3171/stream" in caplog.text
    assert "no picture drawn" in caplog.text


def test_a_person_is_heard(house, caplog):
    caplog.set_level(logging.WARNING)
    run(app_router.playback_report(report(), request({"opus_session": person_cookie("filip")})))
    assert "reported by filip" in caplog.text


def test_a_stranger_cannot_fill_the_log(house):
    with pytest.raises(HTTPException) as refused:
        run(app_router.playback_report(report(), request()))
    assert refused.value.status_code == 401


def test_one_reporter_cannot_flood_the_capped_log(house, caplog, quota):
    caplog.set_level(logging.WARNING)
    box = request({auth.DEVICE_COOKIE: BOX_TOKEN})
    for _ in range(quota.PER_REPORTER):
        run(app_router.playback_report(report(), box))
    for _ in range(3):
        with pytest.raises(HTTPException) as refused:
            run(app_router.playback_report(report(), box))
        assert refused.value.status_code == 429
    assert caplog.text.count("refused for the rest of the minute") == 1
    # someone else still gets through
    run(app_router.playback_report(report(), request({"opus_session": person_cookie("filip")})))
    assert "reported by filip" in caplog.text


def test_the_minute_has_a_ceiling_in_all_and_then_opens_again(quota):
    for n in range(quota.IN_ALL):
        assert quota.take(f"box {n % 7}", 0)
    assert not quota.take("someone new", 1)
    assert quota.take("someone new", quota.WINDOW)
