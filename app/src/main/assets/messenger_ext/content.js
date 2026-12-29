(function () {
    try {
        const script = document.createElement("script");
        script.src = browser.runtime.getURL("inject.js");
        script.onload = function () { this.remove(); };
        (document.head || document.documentElement).appendChild(script);
    } catch (e) {
        console.error("Inject error:", e);
    }

    let port = null;
    try {
        port = browser.runtime.connectNative("browser");
        port.onMessage.addListener((msg) => {
            if (!msg) return;
            window.postMessage({
                type: "HASAN_CMD",
                action: msg.action,
                enabled: msg.enabled,
                gain: msg.gain,
                zoom: msg.zoom
            }, "*");
        });

        window.addEventListener("message", (event) => {
            if (event.source === window && event.data && event.data.type === "HASAN_STATUS") {
                try {
                    port.postMessage({ status: event.data.state });
                } catch (_) {}
            }
        });
    } catch (e) {
        console.error("Port error:", e);
    }
})();
