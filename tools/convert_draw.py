#!/usr/bin/env python3
"""Packs the AnimeGANv2 generator (face_paint_512_v2.pt from github.com/bryandlee/animegan2-pytorch) into assets/draw.bin.

usage: convert_draw.py face_paint_512_v2.pt assets/draw.bin        needs torch and numpy

Big endian. int magic, int count, then for every convolution:
  int flags, in, out, kernel, stride, depthwise
  float scale[out], gamma[out], beta[out], bias[out]
  int width, height, byte weights[width*height*4]   an RGBA8_SNORM texture, laid out as net.frag reads it
"""
import sys
import numpy as np
import torch

UP, ACT, KEEP, ADD, NORM, TANH = 1, 2, 4, 8, 16, 32
d = {k: v.numpy() for k, v in torch.load(sys.argv[1], map_location="cpu", weights_only=True).items()}
out = bytearray()
count = 0


def four(n):
    return (n + 3) // 4


def conv(name, norm, flags, stride=1):
    global count
    w = d.pop(name + ".weight").astype(np.float32)
    o, i, k, _ = w.shape
    dw = i == 1 and o > 3
    bias = d.pop(name + ".bias", np.zeros(o, np.float32))
    scale = np.abs(w).max((1, 2, 3))
    q = np.rint(w / scale[:, None, None, None] * 127).astype(np.int8)
    gamma, beta = np.ones(o), np.zeros(o)
    if norm:
        gamma, beta, flags = d.pop(norm + ".weight"), d.pop(norm + ".bias"), flags | NORM
    pad = np.zeros((four(o) * 4, 1 if dw else four(i) * 4, k, k), np.int8)
    pad[:o, :q.shape[1]] = q
    if dw:      # x = slice, y = kernel cell
        t = pad[:, 0].reshape(four(o), 4, k * k).transpose(2, 0, 1)
    else:       # x = input channel, y = output slice * cells + kernel cell
        t = pad.reshape(four(o), 4, four(i) * 4, k * k).transpose(0, 3, 2, 1).reshape(four(o) * k * k, four(i) * 4, 4)
    out.extend(np.array([flags, o if dw else i, o, k, stride, dw], ">i4").tobytes())
    for v in (scale, gamma, beta, bias):
        out.extend(np.asarray(v, ">f4").tobytes())
    out.extend(np.array([t.shape[1], t.shape[0]], ">i4").tobytes())
    out.extend(t.tobytes())
    count += 1


def cnl(b, extra=0, stride=1):
    conv(b + ".1", b + ".2", ACT | extra, stride)


cnl("block_a.0"); cnl("block_a.1", stride=2); cnl("block_a.2")
cnl("block_b.0", stride=2); cnl("block_b.1")
cnl("block_c.0")
for n in range(1, 5):
    b, res = f"block_c.{n}.layers", n > 1
    cnl(b + ".0", KEEP if res else 0)
    cnl(b + ".1")
    conv(b + ".2", b + ".3", ADD if res else 0)
cnl("block_c.5")
cnl("block_d.0", UP); cnl("block_d.1")
cnl("block_e.0", UP); cnl("block_e.1"); cnl("block_e.2")
conv("out_layer.0", None, TANH)
assert not d, list(d)
with open(sys.argv[2], "wb") as f:
    f.write(np.array([0x44524157, count], ">i4").tobytes() + out)
print(count, "layers,", len(out) // 1024, "KB")
