"""Offline WebGL model QA and optional fallback PNG generation (GPL-3.0-only)."""
import argparse
import base64
from pathlib import Path
import io
import time
from playwright.sync_api import sync_playwright
from PIL import Image, ImageDraw

parser = argparse.ArgumentParser()
parser.add_argument("--browser", required=True, help="Executable for a known local Chromium/Edge/Chrome test browser")
parser.add_argument("--out", required=True, type=Path, help="Local contact-sheet output directory")
parser.add_argument("--write-fallbacks", action="store_true")
args = parser.parse_args()
assets = Path(__file__).resolve().parents[2] / "app/src/main/assets/kurocat-pet"
args.out.mkdir(parents=True, exist_ok=True)
kinds = [("CAT", "ORANGE"), ("RABBIT", "RAGDOLL"), ("BEAR", "BLACK")]
motions = ["IDLE", "PET", "GREET", "THINK", "HAPPY", "YAWN"]

def wait_state(page, predicate, timeout=45):
    # Playwright wait_for_function evaluates source strings inside the page's CSP.
    # A direct developer evaluation per poll keeps unsafe-eval prohibited.
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if page.evaluate("() => " + predicate):
            return
        page.wait_for_timeout(100)
    raise AssertionError("Timed out: "+predicate+"; state="+str(page.evaluate("({ready:window.huePet?.ready,mode:window.huePet?.mode})")))

def viewport(browser):
    context = browser.new_context(viewport={"width": 440, "height": 440}, device_scale_factor=1)
    page = context.new_page()
    remote = []
    page.on("request", lambda r: remote.append(r.url) if not r.url.startswith(("file:", "data:", "blob:")) else None)
    page.route("**/*", lambda r: r.continue_() if r.request.url.startswith(("file:", "data:", "blob:")) else r.abort())
    page.goto((assets / "index.html").as_uri())
    wait_state(page, "window.huePet && huePet.ready")
    return context, page, remote

with sync_playwright() as p:
    shared_args = ["--disable-background-networking", "--disable-dev-shm-usage"]
    browser = p.chromium.launch(executable_path=args.browser, headless=True,
                                args=shared_args + ["--use-angle=swiftshader", "--enable-unsafe-swiftshader"])
    context, page, remote = viewport(browser)
    sheet = Image.new("RGBA", (len(motions)*245, 3*260), (239, 245, 241, 255))
    draw = ImageDraw.Draw(sheet)
    for row, (kind, name) in enumerate(kinds):
        for col, motion in enumerate(motions):
            state = page.evaluate("([k,m,i])=>huePet.setState(k,m,i,true,true)", [kind, motion, col])
            assert state["ready"] and state["mode"] == "webgl", state
            encoded = page.evaluate("huePet.snapshot()")
            assert encoded and encoded.startswith("data:image/png;base64,")
            src = Image.open(io.BytesIO(base64.b64decode(encoded.split(",", 1)[1]))).convert("RGBA")
            bbox = src.getbbox()
            assert bbox and src.getchannel("A").getextrema() == (0, 255), (name, motion, bbox)
            assert bbox[0] > 0 and bbox[1] > 0 and bbox[2] < src.width and bbox[3] < src.height, (name, motion, bbox)
            if motion == "IDLE" and args.write_fallbacks:
                src.resize((360,360),Image.Resampling.LANCZOS).save(assets / ("fallback-" + kind.lower() + ".png"))
            sheet.alpha_composite(src.resize((237,237), Image.Resampling.LANCZOS), (col*245+4,row*260+4))
            draw.text((col*245+8,row*260+244), name+" "+motion, fill=(30,54,46))
            print(name, motion, "live WebGL PASS", bbox)
    sheet.save(args.out / "kurocat-contact-sheet.png")
    page.evaluate("huePet.setState('CAT','IDLE',100,false,true)")
    before = page.evaluate("huePet.frameCount")
    page.wait_for_timeout(450)
    assert page.evaluate("huePet.frameCount") > before, "Idle animation stopped unexpectedly"
    page.evaluate("huePet.setState('CAT','IDLE',100,false,false)")
    before = page.evaluate("huePet.frameCount")
    page.wait_for_timeout(450)
    assert page.evaluate("huePet.frameCount") == before, "Inactive scene still rendering"
    page.evaluate("huePet.setState('CAT','PET',101,true,true)")
    before = page.evaluate("huePet.frameCount")
    page.wait_for_timeout(450)
    assert page.evaluate("huePet.frameCount") == before, "Reduced motion still animating"
    assert not remote, remote
    print("Foreground-only animation and reduced motion PASS")
    # Explicit loss of this disposable WebGL context must recover to static asset.
    page.evaluate("document.querySelector('canvas').getContext('webgl2').getExtension('WEBGL_lose_context').loseContext()")
    wait_state(page, "huePet.mode==='fallback' && huePet.ready", timeout=10)
    assert page.evaluate("document.getElementById('still').naturalWidth") == 360
    print("WebGL context loss fallback PASS")
    context.close()
    browser.close()
    browser = p.chromium.launch(executable_path=args.browser, headless=True,
                                args=shared_args+["--disable-webgl"])
    context,page,remote=viewport(browser)
    for kind,name in kinds:
        page.evaluate("kind=>huePet.setState(kind,'IDLE',0,false,true)",kind)
        wait_state(page, "huePet.ready && huePet.mode==='fallback'")
        assert page.evaluate("document.getElementById('still').naturalWidth") == 360
        assert page.evaluate("document.getElementById('still').getAttribute('src')") == "fallback-"+kind.lower()+".png"
        print(name, "WebGL-disabled fallback PASS")
    assert not remote, remote
    context.close()
    browser.close()
print("All local KuroCat rendering checks passed.")
