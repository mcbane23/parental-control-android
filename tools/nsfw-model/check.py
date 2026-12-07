import sys, numpy as np, tensorflow as tf
it = tf.lite.Interpreter(model_path=sys.argv[1]); it.allocate_tensors()
i = it.get_input_details()[0]; o = it.get_output_details()[0]
for p in sys.argv[2:]:
    img = tf.image.resize(tf.io.decode_image(open(p,'rb').read(), channels=3), [224,224]).numpy()[None] / 255.0
    it.set_tensor(i['index'], img.astype(np.float32)); it.invoke(); print(p, np.round(it.get_tensor(o['index']),3))
