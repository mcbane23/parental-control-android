# Picture check model

`app/src/main/assets/nsfw_mobilenet_v2.tflite` is the "MobileNetV2 Mid" model of
[NSFWJS](https://github.com/infinitered/nsfwjs) by Infinite Red (MIT licence, trained by
[GantMan/nsfw_model](https://github.com/GantMan/nsfw_model), MIT licence), converted from its
TensorFlow.js graph files to TensorFlow Lite with weight quantization (about 4.7 MB).

- Input: 1 x 224 x 224 x 3 float, RGB values from 0 to 1.
- Output: 1 x 5 float, chances of drawing, hentai, neutral, porn, sexy.
- SHA-256: a9b9856e111ea56ee64299aa7d2a523db5de4c0048177b7261cc2f0da3060a95

To make it again (Python with `tensorflow-cpu`):

```
mkdir mid && cd mid
for f in model.json group1-shard1of2 group1-shard2of2; do
  curl -O https://raw.githubusercontent.com/infinitered/nsfwjs/master/models/mobilenet_v2_mid/$f
done
cd .. && python convert.py mid nsfw_mobilenet_v2.tflite
python check.py nsfw_mobilenet_v2.tflite some-picture.jpg
```

`convert.py` rebuilds the graph with plain TensorFlow ops (the TensorFlow.js file uses fused
ops that the TensorFlow Lite converter cannot read directly).
