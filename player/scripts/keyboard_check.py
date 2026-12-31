"""Plays the converted Scratch project space-ping-pong (scratch_check.sh) in headless Chrome (cdp.py) with real key
events: W must move only the left paddle, the up arrow only the right one, though both share an on-screen button, and
a released key must stop its paddle. Usage: python3 keyboard_check.py <chrome> <url>"""
import sys
import time

from cdp import Chrome

# The paddles are the longest white lines in the stage's left and right quarter: their middles, in % from the top.
PADDLES = """(() => {
  const stage = document.getElementById('canvas')
  const copy = Object.assign(document.createElement('canvas'), {width: 480, height: 360})
  const context = copy.getContext('2d')
  context.drawImage(stage, 0, 0, 480, 360)
  const data = context.getImageData(0, 0, 480, 360).data
  const middle = from => {
    let best = 0, at = -1
    for (let x = from; x < from + 120; x++)
      for (let y = 0, run = 0; y < 360; y++) {
        const i = (y * 480 + x) * 4
        run = Math.min(data[i], data[i + 1], data[i + 2]) > 180 ? run + 1 : 0
        if (run > best) [best, at] = [run, y - run / 2]
      }
    return best > 60 ? Math.round(at / 3.6) : -1
  }
  return [middle(0), middle(360)]
})()"""


def fail(message):
    print(f"keyboard: {message}")
    print("\n".join(browser.console[-20:]))
    sys.exit(1)


def key(event, name, code):
    browser.send("Input.dispatchKeyEvent", page, type=event, key=name, code=code)


chrome, url = sys.argv[1], sys.argv[2]
with Chrome(chrome, ["--window-size=480,800", "--autoplay-policy=no-user-gesture-required"]) as browser:
    page = browser.open()
    browser.send("Page.navigate", page, url=url)
    end = time.monotonic() + 180
    while min(browser.evaluate(page, PADDLES) or [-1]) < 0:
        if time.monotonic() > end:
            fail("the paddles did not appear")
        time.sleep(1)
    time.sleep(2)  # the scripts that read the keys start after the paddles show up
    for name, code, moves, stays in (("w", "KeyW", 0, 1), ("ArrowUp", "ArrowUp", 1, 0)):
        before = browser.evaluate(page, PADDLES)
        key("rawKeyDown", name, code)
        time.sleep(1)
        key("keyUp", name, code)
        time.sleep(0.5)
        after = browser.evaluate(page, PADDLES)
        time.sleep(0.5)
        later = browser.evaluate(page, PADDLES)
        print(f"keyboard: {name} moved the paddles from {before} to {after}")
        if after[moves] > before[moves] - 5 or abs(after[stays] - before[stays]) > 1 or abs(later[moves] - after[moves]) > 1:
            fail(f"{name} must move only its own paddle up, and only while held (then {later})")
    if browser.errors:
        fail("the page reported an error")
