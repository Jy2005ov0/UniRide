#!/usr/bin/env python3
"""
Turns the scene recordings from demo_video.py into one landscape demo video: a title card, each scene with
the phone screen on the left and a caption on the right, and a closing card with the download link.

Usage: demo_compose.py clips-dir output.mp4
"""
import json
import re
import os
import subprocess
import sys
import textwrap

CLIPS, OUTPUT = sys.argv[1], sys.argv[2]
FONT = "app/src/main/res/font/"
BOLD, SEMI, REG = FONT + "jakarta_extrabold.ttf", FONT + "jakarta_semibold.ttf", FONT + "jakarta_regular.ttf"
INK, LIME, EMERALD, SOFT = "0x0F1F1A", "0xD4F26A", "0x12A06E", "0xCFE0D8"
W, H, FPS = 1920, 1080, 60
WORK = os.path.join(CLIPS, "work")
os.makedirs(WORK, exist_ok=True)
ENC = ["-c:v", "libx264", "-preset", "medium", "-crf", "20", "-pix_fmt", "yuv420p", "-r", str(FPS)]


def run(cmd):
    print("+", " ".join(cmd)[:200], flush=True)
    subprocess.run(cmd, check=True)


def text_file(name, text):
    path = os.path.join(WORK, name + ".txt")
    with open(path, "w") as f:
        f.write(text)
    return path


def draw(name, text, font, size, colour, x, y):
    """A drawtext filter that reads its text from a file, so no escaping is needed."""
    return (f"drawtext=fontfile={font}:textfile={text_file(name, text)}:fontsize={size}:"
            f"fontcolor={colour}:x={x}:y={y}:line_spacing=16")


def duration(path):
    out = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", path],
                         capture_output=True, text=True).stdout.strip()
    try:
        return float(out)
    except ValueError:
        # No length in the header (a recording that was not closed cleanly): decode it to find out.
        log = subprocess.run(["ffmpeg", "-i", path, "-f", "null", "-"], capture_output=True, text=True).stderr
        times = re.findall(r"time=(\d+):(\d+):([\d.]+)", log)
        h, m, sec = times[-1] if times else (0, 0, 0)
        return int(h) * 3600 + int(m) * 60 + float(sec)


def distinct_frames(src):
    """How many frames differ from the one before: a still screen has only one."""
    log = subprocess.run(["ffmpeg", "-v", "info", "-i", src, "-vf", "mpdecimate,showinfo", "-f", "null", "-"],
                         capture_output=True, text=True).stderr
    return len(re.findall(r"Parsed_showinfo.* n:", log))


def clean(src):
    """Re-save a screen recording with a proper header and steady timing, so every later step can read it."""
    out = os.path.join(WORK, "clean_" + os.path.basename(src))
    run(["ffmpeg", "-y", "-v", "error", "-fflags", "+genpts", "-i", src, "-an", "-c:v", "libx264",
         "-preset", "veryfast", "-crf", "12", "-pix_fmt", "yuv420p", out])
    return out


def card(name, lines, seconds):
    """A plain title card. lines: (text, font, size, colour, y)."""
    filters = [draw(f"{name}{i}", t, f, s, c, "(w-text_w)/2", y) for i, (t, f, s, c, y) in enumerate(lines)]
    filters.append(f"drawbox=x=(iw-160)/2:y=300:w=160:h=8:color={EMERALD}:t=fill")
    filters += [f"fade=t=in:d=0.6", f"fade=t=out:st={seconds - 0.6}:d=0.6"]
    out = os.path.join(WORK, name + ".mp4")
    run(["ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i", f"color=c={INK}:s={W}x{H}:r={FPS}:d={seconds}",
         "-vf", ",".join(filters), *ENC, out])
    return out


KEEP_PAUSE, MAX_SPEED, TARGET, MIN_SECS = 2.0, 1.0, 22.0, 8.0


def frozen(src):
    """Stretches where the screen does not change (the emulator loading or waiting), from freezedetect."""
    log = subprocess.run(["ffmpeg", "-v", "info", "-i", src, "-vf", "freezedetect=n=0.002:d=2.4", "-f", "null", "-"],
                         capture_output=True, text=True).stderr
    starts = [float(x) for x in re.findall(r"freeze_start: ([\d.]+)", log)]
    ends = [float(x) for x in re.findall(r"freeze_end: ([\d.]+)", log)]
    ends += [duration(src)] * (len(starts) - len(ends))
    return list(zip(starts, ends))


def last_frame(src, i):
    png = os.path.join(WORK, f"still{i:02d}.png")
    run(["ffmpeg", "-y", "-v", "error", "-sseof", "-1", "-i", src, "-update", "1", "-frames:v", "1", png])
    if not os.path.exists(png):
        run(["ffmpeg", "-y", "-v", "error", "-i", src, "-frames:v", "1", png])
    return png


def blank(path, secs, crop=""):
    """True if any of a few sampled frames is a single flat colour (or cannot be read)."""
    # Skip the fades at either end; a screen of the app always has text, so its brightness spreads widely.
    for t in (1.0, secs * 0.35, secs * 0.65, max(1.0, secs - 1.0)):
        log = subprocess.run(["ffmpeg", "-v", "info", "-ss", f"{t:.2f}", "-i", path, "-frames:v", "1",
                              "-vf", crop + "signalstats,metadata=print", "-f", "null", "-"],
                             capture_output=True, text=True).stderr
        lo = re.search(r"signalstats\.YMIN=(\d+)", log)
        hi = re.search(r"signalstats\.YMAX=(\d+)", log)
        if not lo or not hi or int(hi.group(1)) - int(lo.group(1)) < 40:
            return True
    return False


def scene(i, total, s):
    src = clean(os.path.join(CLIPS, s["file"]))
    raw = duration(src)
    # Cut each still stretch down to a short pause, so motion keeps its real speed but waiting is gone.
    cuts = [(a + KEEP_PAUSE / 2, b - KEEP_PAUSE / 2) for a, b in frozen(src) if b - a > KEEP_PAUSE + 0.2]
    kept = raw - sum(b - a for a, b in cuts)
    # Only a gentle speed-up if a scene is still long; short ones hold their last frame.
    speed = min(MAX_SPEED, max(1.0, kept / TARGET))
    played = kept / speed
    hold = max(2.0, MIN_SECS - played)
    secs = played + hold
    ph = 940
    pw = 424  # 940 x 720/1600, rounded to an even width
    px, py = 330, (H - ph) // 2
    phone = os.path.join(WORK, f"phone{i:02d}.mp4")
    # A screen that never moves is saved as one or two frames. Some ffmpeg builds play such a clip as
    # nothing at all, so a still scene uses its last frame as a looped picture instead.
    still = distinct_frames(src) < 3
    if not still:
        smooth = f"mpdecimate,minterpolate=fps={FPS}:mi_mode=mci:mc_mode=aobmc:me_mode=bidir:vsbmc=1:scd=fdiff,"
        select = "+".join(f"between(t,{a:.2f},{b:.2f})" for a, b in cuts)
        trim = f"select='not({select})'," if cuts else ""
        run(["ffmpeg", "-y", "-v", "error", "-i", src, "-vf",
             f"fps={FPS},{trim}setpts=N/{FPS}/TB/{speed:.3f},scale={pw}:{ph},"
             # The emulator draws about 9 frames a second: rebuild the in-between frames from the motion.
             + smooth +
             f"tpad=stop_mode=clone:stop_duration={hold + 1:.2f},setsar=1",
             "-t", f"{secs:.2f}", *ENC, phone])
        # Never ship an empty phone: if the motion pass lost the picture, fall back to a still.
        if blank(phone, secs):
            print(f"scene {i}: the motion pass came out empty, using a still frame", flush=True)
            still = True
    if still:
        png = last_frame(src, i)
        cuts, kept, speed, played = [], 0.0, 1.0, 0.0
        hold = secs = MIN_SECS
        run(["ffmpeg", "-y", "-v", "error", "-loop", "1", "-framerate", str(FPS), "-t", f"{secs:.2f}", "-i", png,
             "-vf", f"scale={pw}:{ph},setsar=1", "-t", f"{secs:.2f}", *ENC, phone])
    # One drawtext per caption line: some ffmpeg builds draw a line break as a box.
    lines = textwrap.wrap(s["caption"], 40)
    caption = ",".join(draw(f"c{i}_{k}", line, REG, 38, SOFT, 900, 500 + k * 62) for k, line in enumerate(lines))
    filters = (
        f"[0:v]setpts=PTS-STARTPTS,tpad=stop_mode=clone:stop_duration=1,setsar=1[ph];"
        f"[1:v]drawbox=x={px - 10}:y={py - 10}:w={pw + 20}:h={ph + 20}:color=0x2B463D:t=fill[bg];"
        f"[bg][ph]overlay={px}:{py}:eof_action=repeat,"
        + draw(f"n{i}", f"{i:02d} / {total:02d}", SEMI, 30, LIME, 900, 300) + ","
        + draw(f"t{i}", s["title"], BOLD, 72, "white", 900, 350) + ","
        + f"drawbox=x=900:y=460:w=120:h=6:color={EMERALD}:t=fill,"
        + caption + ","
        + draw(f"b{i}", "UniRide", BOLD, 32, LIME, 900, 960) + ","
        + f"fade=t=in:d=0.6,fade=t=out:st={secs - 0.6:.2f}:d=0.6[v]"
    )
    out = os.path.join(WORK, f"part{i:02d}.mp4")
    print(f"scene {i}: {raw:.1f} s recorded, {raw - kept:.1f} s of waiting cut, {speed:.2f}x, {secs:.1f} s in the video", flush=True)
    run(["ffmpeg", "-y", "-v", "error", "-i", phone,
         "-f", "lavfi", "-i", f"color=c={INK}:s={W}x{H}:r={FPS}:d={secs:.2f}",
         "-filter_complex", filters, "-map", "[v]", "-t", f"{secs:.2f}", *ENC, out])
    if blank(out, secs, f"crop={pw}:{ph}:{px}:{py},"):
        sys.exit(f"scene {i}: the phone is still empty in {out}")
    return out


def main():
    scenes = json.load(open(os.path.join(CLIPS, "scenes.json")))
    parts = [card("intro", [
        ("UniRide", BOLD, 150, LIME, 340),
        ("Share the ride to campus.", SEMI, 56, "white", 540),
        ("A carpool app for UTAR Kampar students", REG, 36, SOFT, 640),
    ], 4.5)]
    for i, s in enumerate(scenes, 1):
        parts.append(scene(i, len(scenes), s))
    parts.append(card("outro", [
        ("Try UniRide", BOLD, 110, LIME, 340),
        ("Download the app for Android 8.0 or newer:", REG, 40, SOFT, 520),
        ("github.com/Jy2005ov0/UniRide", SEMI, 58, "white", 590),
    ], 6))
    lst = os.path.join(WORK, "list.txt")
    with open(lst, "w") as f:
        f.writelines(f"file '{os.path.abspath(p)}'\n" for p in parts)
    run(["ffmpeg", "-y", "-v", "error", "-f", "concat", "-safe", "0", "-i", lst, "-c", "copy",
         "-movflags", "+faststart", OUTPUT])
    total = duration(OUTPUT)
    print(f"video: {OUTPUT}, {total:.1f} s, {os.path.getsize(OUTPUT) / 1e6:.1f} MB")
    # A contact sheet of 24 frames, so the result can be checked without playing it.
    step = max(total / 24, 1)
    run(["ffmpeg", "-y", "-v", "error", "-i", OUTPUT, "-vf", f"fps=1/{step:.2f},scale=480:270,tile=6x4",
         "-frames:v", "1", os.path.join(os.path.dirname(OUTPUT) or ".", "demo-sheet.png")])


if __name__ == "__main__":
    main()
