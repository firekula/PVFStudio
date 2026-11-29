"""Compare the submitted mounted-knight clip with fixed-camera desktop renderer captures."""
import argparse
import json
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

OFFSETS_MS = (0, 150, 400, 500, 700, 733)
VIEWPORT = (324, 330)


def warm_pixels(image):
    red, _, blue = np.asarray(image, dtype=np.int16).transpose(2, 0, 1)
    # Exclude the recording controls at the bottom of the supplied clip.
    red, blue = red[:312], blue[:312]
    return int(np.count_nonzero((red > 210) & (blue < 46) & (red - blue > 185)))


def hoof_highlight(image):
    # Bottom 38 pixels of the actor. The green channel excludes the red floor marker.
    red, green, blue = np.asarray(image, dtype=np.int16)[274:312].transpose(2, 0, 1)
    return int(np.count_nonzero((red > 212) & (green > 120) & (blue < 50) & (red - blue > 170)))


def read_clip(path):
    capture = cv2.VideoCapture(str(path))
    frames = []
    try:
        while True:
            ok, pixels = capture.read()
            if not ok:
                break
            timestamp = capture.get(cv2.CAP_PROP_POS_MSEC)
            frames.append((timestamp, Image.fromarray(cv2.cvtColor(pixels, cv2.COLOR_BGR2RGB))))
    finally:
        capture.release()
    if len(frames) != 303 or frames[0][1].size != VIEWPORT:
        raise ValueError('Expected the supplied 303-frame mounted-knight reference clip')
    return frames


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('video', type=Path)
    parser.add_argument('desktop', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()

    frames = read_clip(args.video)
    activation = next((i for i, (time, frame) in enumerate(frames)
                       if time > 2200 and warm_pixels(frame) > 15000), None)
    if activation != 153:
        raise ValueError('Expected armor activation at frame 153 in the supplied recording')
    start_ms = frames[activation][0]
    thumbnail_size = (240, 244)
    sheet = Image.new('RGB', (len(OFFSETS_MS) * 252 + 12, 632), '#202329')
    draw = ImageDraw.Draw(sheet)
    normal = ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 17)
    title = ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 22)
    draw.text((12, 8), '无头骑士 · 组合霸体', font=title, fill='white')
    draw.text((12, 44), '参考录像', font=normal, fill='#d6dce5')
    draw.text((12, 340), 'PVFStudio · 手动触发霸体后的时间', font=normal, fill='#d6dce5')
    rows = []
    for column, offset in enumerate(OFFSETS_MS):
        index = min(range(len(frames)), key=lambda i: abs(frames[i][0] - start_ms - offset))
        timestamp, reference = frames[index]
        with Image.open(args.desktop / f'headless-video-{offset}-sprite.png') as capture:
            preview = capture.convert('RGB')
        if preview.size != reference.size:
            raise ValueError('Use a desktop capture with the fixed 324 × 330 viewport')
        x = 12 + column * 252
        sheet.paste(reference.resize(thumbnail_size, Image.Resampling.LANCZOS), (x, 70))
        sheet.paste(preview.resize(thumbnail_size, Image.Resampling.LANCZOS), (x, 369))
        draw.text((x, 315), f'{timestamp / 1000:.3f} s', font=normal, fill='#d6dce5')
        draw.text((x, 609), f'{offset} ms', font=normal, fill='#d6dce5')
        rows.append(dict(preview_ms=offset, video_frame=index, video_pts_ms=timestamp,
                         video_warm_pixels=warm_pixels(reference), preview_warm_pixels=warm_pixels(preview),
                         video_hoof_pixels=hoof_highlight(reference), preview_hoof_pixels=hoof_highlight(preview)))

    # During the #13 to #8 step the colored hooves are visible on reference frame 195
    # (also on 196), then disappear by frame 197. Check the same direction in the preview.
    transition, settled = rows[-2:]
    if (transition['video_frame'], settled['video_frame']) != (195, 197):
        raise ValueError('Expected the gait transition at video frames 195 and 197')
    for key in ('video_hoof_pixels', 'preview_hoof_pixels'):
        if transition[key] < 2 * settled[key] or transition[key] - settled[key] < 300:
            raise ValueError(f'Gait silhouette did not settle at 733 ms: {key} {transition[key]} -> {settled[key]}')

    args.output.mkdir(parents=True, exist_ok=True)
    sheet.save(args.output / 'mounted-armor-comparison.png')
    (args.output / 'video-frames.json').write_text(json.dumps(rows, indent=2), encoding='utf-8')
    print(json.dumps(rows))


if __name__ == '__main__':
    main()
