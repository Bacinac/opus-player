(() => {
    const v = Array.from(document.querySelectorAll("video")).find(
        x => x.videoWidth > 0 && !x.paused && !x.ended && x.readyState >= 2
    );
    if (!v || typeof v.getVideoPlaybackQuality !== "function") return null;
    const q = v.getVideoPlaybackQuality();
    return [v.videoWidth, v.videoHeight, v.currentTime, q.totalVideoFrames, q.droppedVideoFrames];
})();
