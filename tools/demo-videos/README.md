# OpenJump sample videos

Run the generator from the repository root with Node.js and FFmpeg built with
librsvg and libx264. Android packages the existing MP4s directly.

```sh
# Regenerate the three bundled clips
node tools/demo-videos/render.mjs

# Preview a single clip in a separate directory
node tools/demo-videos/render.mjs /tmp/openjump-preview encoder_squat
```

The optional second argument accepts `cmj`, `encoder_squat` or `encoder_pullup`.
All clips are silent 360 × 640 H.264 at 60 fps. Keep instructions in Android
strings and preserve the visual calibration references.

| Clip | Reference in the decoded video (zero-based frames) |
| --- | --- |
| CMJ | Last toe contact at frame 49, first landing contact at 79. |
| Squat | 45 cm plate, 79.2 px diameter, starting centre (186, 259). Three 96 px descents. |
| Pull-up | 25 cm between yellow pins at (155, 315) and (205, 315). The white buckle starts at (180, 315) and rises 108 px per repetition. |

When replacing a shipped clip, change its cache filename in `DemoSampleVideo.kt`
so existing installations will load the new version. Check the exported MP4s
with FFmpeg on the path.

```sh
bash gradlew :app:testDebugUnitTest --tests '*LiveEncoderEndToEndValidationTest.*bundled*'
```

## Settings gallery

The static WebP thumbnails come directly from the three bundled clips.
Regenerate them from the repository root after changing the footage.

```sh
for clip in cmj:1.06 encoder_squat:0.83 encoder_pullup:0.35; do
  name=${clip%:*}
  ffmpeg -loglevel error -ss "${clip#*:}" -i "app/src/main/res/raw/demo_${name}_sample.mp4" \
    -frames:v 1 -vf 'scale=180:320:flags=lanczos' -quality 87 -y \
    "app/src/main/res/drawable-nodpi/demo_${name}_preview.webp"
done
```
