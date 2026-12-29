(function () {
    if (window.__hasanInjected) return;
    window.__hasanInjected = true;

    window.__hasanMicBoost = 4.0;
    window.__hasanMuted = false;
    window.__hasanZoom = 1.0;
    window.__hasanGainNodes = [];
    window.__hasanAudioCtx = null;

    // 1. Booster Microphone via Web Audio API (getUserMedia hook)
    if (navigator.mediaDevices && navigator.mediaDevices.getUserMedia) {
        const origGetUserMedia = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);

        navigator.mediaDevices.getUserMedia = async function (constraints) {
            const rawStream = await origGetUserMedia(constraints);

            if (!constraints || !constraints.audio || rawStream.getAudioTracks().length === 0) {
                return rawStream;
            }

            try {
                const AudioCtx = window.AudioContext || window.webkitAudioContext;
                if (!window.__hasanAudioCtx) {
                    window.__hasanAudioCtx = new AudioCtx();
                }
                const ctx = window.__hasanAudioCtx;
                if (ctx.state === "suspended") {
                    await ctx.resume();
                }

                const source = ctx.createMediaStreamSource(rawStream);

                const compressor = ctx.createDynamicsCompressor();
                compressor.threshold.setValueAtTime(-20, ctx.currentTime);
                compressor.knee.setValueAtTime(15, ctx.currentTime);
                compressor.ratio.setValueAtTime(6, ctx.currentTime);
                compressor.attack.setValueAtTime(0.003, ctx.currentTime);
                compressor.release.setValueAtTime(0.25, ctx.currentTime);

                const gainNode = ctx.createGain();
                gainNode.gain.setValueAtTime(window.__hasanMicBoost, ctx.currentTime);
                window.__hasanGainNodes.push(gainNode);

                const dest = ctx.createMediaStreamDestination();
                source.connect(compressor);
                compressor.connect(gainNode);
                gainNode.connect(dest);

                const boostedStream = new MediaStream();
                dest.stream.getAudioTracks().forEach(t => boostedStream.addTrack(t));
                rawStream.getVideoTracks().forEach(t => boostedStream.addTrack(t));
                return boostedStream;
            } catch (e) {
                return rawStream;
            }
        };
    }

    function applyZoom(zoomFactor) {
        window.__hasanZoom = zoomFactor;
        if (document.documentElement) {
            document.documentElement.style.zoom = String(zoomFactor);
        }
    }

    function syncMediaElements() {
        const els = document.querySelectorAll("audio, video");
        els.forEach(el => {
            try {
                el.volume = 1.0;
                el.muted = window.__hasanMuted;
            } catch (_) {}
        });
    }

    function findClickable(keywords) {
        const candidates = Array.from(
            document.querySelectorAll('[role="button"], button, a[role="button"]')
        );
        for (const kw of keywords) {
            const found = candidates.find(el => {
                if (el.offsetParent === null) return false;
                const label = (
                    (el.getAttribute("aria-label") || "") + " " +
                    (el.getAttribute("title") || "") + " " +
                    (el.innerText || "")
                ).toLowerCase().trim();
                return label.includes(kw);
            });
            if (found) return found;
        }
        return null;
    }

    function reportStatus() {
        const isLogin = !!document.querySelector('input[name="email"], input[name="pass"]');
        const inCall = !!findClickable([
            "leave call", "end call", "hang up", "কল শেষ করুন", "কল কাটুন", "ছেড়ে দিন"
        ]);
        const state = inCall ? "IN_CALL" : (isLogin ? "LOGIN" : "LOGGED_IN");
        window.postMessage({ type: "HASAN_STATUS", state: state }, "*");
    }

    setInterval(() => {
        syncMediaElements();
        if (document.documentElement && window.__hasanZoom !== 1.0) {
            document.documentElement.style.zoom = String(window.__hasanZoom);
        }
        reportStatus();
    }, 1000);

    function performCall() {
        const joinKeywords = [
            "join call", "join now", "accept", "answer", "join",
            "কলে যোগ দিন", "যোগ দিন", "কল ধরুন", "উত্তর দিন"
        ];
        const startKeywords = [
            "start a voice call", "start an audio call", "voice call", "audio call",
            "start a video call", "video call", "অডিও কল", "ভয়েস কল", "ভিডিও কল"
        ];
        const btn = findClickable(joinKeywords) || findClickable(startKeywords);
        if (btn) {
            btn.click();
            setTimeout(() => {
                const lobbyJoin = findClickable(["join call", "join now", "যোগ দিন"]);
                if (lobbyJoin) lobbyJoin.click();
            }, 1500);
        }
    }

    function performEndCall() {
        const endKeywords = [
            "leave call", "end call", "hang up", "decline", "cancel",
            "কল শেষ করুন", "কল কাটুন", "ছেড়ে দিন", "প্রত্যাখ্যান"
        ];
        const btn = findClickable(endKeywords);
        if (btn) btn.click();
    }

    window.addEventListener("message", (event) => {
        if (!event.data || event.source !== window) return;
        const data = event.data;

        if (data.type === "HASAN_CMD") {
            if (data.action === "CALL") {
                performCall();
            } else if (data.action === "END_CALL") {
                performEndCall();
            } else if (data.action === "SET_SPEAKER") {
                window.__hasanMuted = !data.enabled;
                syncMediaElements();
            } else if (data.action === "SET_MIC_BOOST") {
                const val = parseFloat(data.gain) || 4.0;
                window.__hasanMicBoost = val;
                if (window.__hasanAudioCtx) {
                    const now = window.__hasanAudioCtx.currentTime;
                    window.__hasanGainNodes.forEach(g => {
                        try { g.gain.setValueAtTime(val, now); } catch (_) {}
                    });
                }
            } else if (data.action === "SET_ZOOM") {
                applyZoom(parseFloat(data.zoom) || 1.0);
            } else if (data.action === "FOCUS_LOGIN") {
                const emailInput = document.querySelector('input[name="email"]');
                if (emailInput) emailInput.focus();
            }
        }
    });
})();
