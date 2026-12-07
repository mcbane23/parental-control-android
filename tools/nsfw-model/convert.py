import json, sys, base64, numpy as np, tensorflow as tf
d = sys.argv[1]
m = json.load(open(d + '/model.json'))
buf = b''.join(open(d + '/' + p, 'rb').read() for g in m['weightsManifest'] for p in g['paths'])
W = {}; off = 0
for g in m['weightsManifest']:
    for w in g['weights']:
        shape = w['shape']; n = int(np.prod(shape)) if shape else 1
        q = w.get('quantization')
        if q:
            qd = np.dtype(q['dtype']); arr = np.frombuffer(buf, qd, n, off).astype(np.float32); off += n * qd.itemsize
            if 'scale' in q: arr = arr * q['scale'] + q['min']
        else:
            dt = {'float32': np.float32, 'int32': np.int32}[w['dtype']]
            arr = np.frombuffer(buf, dt, n, off); off += n * 4
        W[w['name']] = arr.reshape(shape)
nodes = m['modelTopology']['node']
def s(a): return base64.b64decode(a['s']).decode()
def ints(a): return [int(i) for i in a['list']['i']]
def fused(n): return [base64.b64decode(x).decode() for x in n['attr']['fused_ops']['list'].get('s', [])]
def run(x):
    v = {}
    for n in nodes:
        op = n['op']; ins = [v[i.split(':')[0]] for i in n.get('input', []) if not i.startswith('^')]; a = n.get('attr', {})
        if op == 'Const': v[n['name']] = tf.constant(W[n['name']]) if n['name'] in W else tf.constant(tf.make_ndarray(__import__('google.protobuf.json_format', fromlist=['x']).ParseDict(a['value']['tensor'], tf.compat.v1.TensorProto())))
        elif op == 'Placeholder': v[n['name']] = x
        elif op in ('_FusedConv2D', 'FusedDepthwiseConv2dNative'):
            st = ints(a['strides']); pad = s(a['padding']); dil = ints(a['dilations']) if 'dilations' in a else [1,1,1,1]
            if op == '_FusedConv2D': y = tf.nn.conv2d(ins[0], ins[1], st, pad, dilations=dil)
            else: y = tf.nn.depthwise_conv2d(ins[0], ins[1], st, pad, dilations=dil[1:3])
            for f in fused(n):
                if f == 'BiasAdd': y = tf.nn.bias_add(y, ins[2])
                elif f == 'Relu6': y = tf.nn.relu6(y)
                elif f == 'Relu': y = tf.nn.relu(y)
                else: raise Exception(f)
            v[n['name']] = y
        elif op == '_FusedMatMul':
            y = tf.matmul(ins[0], ins[1], transpose_a=a.get('transpose_a',{}).get('b',False), transpose_b=a.get('transpose_b',{}).get('b',False))
            for f in fused(n):
                if f == 'BiasAdd': y = tf.nn.bias_add(y, ins[2])
                else: raise Exception(f)
            v[n['name']] = y
        elif op == 'AddV2': v[n['name']] = ins[0] + ins[1]
        elif op == 'Mul': v[n['name']] = ins[0] * ins[1]
        elif op == 'Sub': v[n['name']] = ins[0] - ins[1]
        elif op == 'AvgPool': v[n['name']] = tf.nn.avg_pool2d(ins[0], ints(a['ksize']), ints(a['strides']), s(a['padding']))
        elif op == 'Squeeze': v[n['name']] = tf.squeeze(ins[0], ints(a['squeeze_dims']) if 'squeeze_dims' in a else None)
        elif op == 'Softmax': v[n['name']] = tf.nn.softmax(ins[0])
        elif op == 'Identity': v[n['name']] = tf.identity(ins[0])
        else: raise Exception(op)
    return v['Identity']
for n in nodes:
    if n['op'] in ('Mul','Sub'): print(n['name'][-40:], [ (i[-40:], W.get(i, None) if i in W else '') for i in n['input']])
f = tf.function(run, input_signature=[tf.TensorSpec([1, 224, 224, 3], tf.float32, name='input')])
print('zeros', f(tf.zeros([1,224,224,3])).numpy(), 'gray', f(tf.fill([1,224,224,3], 0.5)).numpy())
conv = tf.lite.TFLiteConverter.from_concrete_functions([f.get_concrete_function()], f)
conv.optimizations = [tf.lite.Optimize.DEFAULT]
tfl = conv.convert(); open(sys.argv[2], 'wb').write(tfl)
it = tf.lite.Interpreter(model_content=tfl); it.allocate_tensors()
i = it.get_input_details()[0]; o = it.get_output_details()[0]; print(i['shape'], i['dtype'], o['shape'])
it.set_tensor(i['index'], np.full([1,224,224,3], 0.5, np.float32)); it.invoke(); print('tflite gray', it.get_tensor(o['index']))
