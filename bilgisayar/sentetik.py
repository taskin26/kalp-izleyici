"""Test için yapay EKG üretir (P-QRS-T dalgaları Gauss eğrileriyle)."""

import math
import random


def _gauss(t, merkez, gen, genlik):
    return genlik * math.exp(-0.5 * ((t - merkez) / gen) ** 2)


def _st_kayma(t):
    """J noktasından T sonuna kadar 1 olan, kenarları yumuşak pencere."""
    if t < 0.04 or t > 0.36:
        return 0.0
    if t < 0.06:
        return 0.5 - 0.5 * math.cos(math.pi * (t - 0.04) / 0.02)
    if t < 0.26:
        return 1.0
    return 0.5 + 0.5 * math.cos(math.pi * (t - 0.26) / 0.10)


def atim_dalgasi(t, st_uv=0.0, olcek=1.0):
    """R tepesine göre t saniyedeki gerilim (µV)."""
    v = (_gauss(t, -0.20, 0.025, 120)
         + _gauss(t, -0.035, 0.010, -120)
         + _gauss(t, 0.0, 0.011, 1300)
         + _gauss(t, 0.035, 0.012, -300)
         + _gauss(t, 0.28, 0.050, 300))
    return olcek * v + st_uv * _st_kayma(t)


def ekg_uret(fs, sure_s, nabiz=72, st_fonk=None, rr_fonk=None, gurultu=15.0,
             kayma=150.0, tohum=1):
    """sure_s saniyelik EKG üretir. st_fonk(t) -> µV, rr_fonk(i, rng) -> saniye."""
    rng = random.Random(tohum)
    n = int(sure_s * fs)
    sinyal = [0.0] * n
    t_r = 0.5
    i = 0
    r_zamanlari = []
    while t_r < sure_s + 1:
        r_zamanlari.append(t_r)
        rr = rr_fonk(i, rng) if rr_fonk else 60.0 / nabiz * (1 + 0.03 * rng.uniform(-1, 1))
        t_r += rr
        i += 1
    for tr in r_zamanlari:
        st = st_fonk(tr) if st_fonk else 0.0
        bas = max(0, int((tr - 0.35) * fs))
        son = min(n, int((tr + 0.55) * fs))
        for k in range(bas, son):
            sinyal[k] += atim_dalgasi(k / fs - tr, st)
    for k in range(n):
        t = k / fs
        sinyal[k] += kayma * math.sin(2 * math.pi * 0.25 * t) + rng.gauss(0, gurultu)
    return sinyal, r_zamanlari
