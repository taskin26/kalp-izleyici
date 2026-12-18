"""Analiz motorunu yapay EKG ile test eder:  python test_analiz.py"""

from kalp_analiz import EkgAnaliz
from sentetik import ekg_uret


def calistir(fs, sinyal):
    a = EkgAnaliz(fs)
    for v in sinyal:
        a.ornek_ekle(v)
    return a


def test_nabiz_ve_st(fs):
    # 0-180 sn normal, 180-360 sn ST 150 µV çökme
    sinyal, r = ekg_uret(fs, 360, nabiz=75,
                         st_fonk=lambda t: -150.0 if t > 180 else 0.0)
    a = calistir(fs, sinyal)
    once = [o.olcum.st for o in a.ozetler if o.olcum and 60 < o.ornek / fs < 180]
    sonra = [o.olcum.st for o in a.ozetler if o.olcum and o.ornek / fs > 220]
    nabizlar = [o.nabiz for o in a.ozetler if o.nabiz and o.ornek / fs > 30]
    ref = sum(once) / len(once)
    fark = sum(sonra) / len(sonra) - ref
    ort_nabiz = sum(nabizlar) / len(nabizlar)
    print(f"[{fs} Hz] nabız {ort_nabiz:.1f} (beklenen ~75), "
          f"ST değişimi {fark:.0f} µV (beklenen -150), "
          f"önce dalgalanma {max(once) - min(once):.0f} µV")
    assert 70 < ort_nabiz < 80
    assert -185 < fark < -115, fark
    assert max(once) - min(once) < 40
    assert not a.olaylar, a.olaylar


def test_duzensiz_ritim(fs):
    normal, _ = ekg_uret(fs, 150, nabiz=70, tohum=2)
    af, _ = ekg_uret(fs, 150, rr_fonk=lambda i, g: g.uniform(0.45, 1.1), tohum=3)
    dn = calistir(fs, normal).ozetler[-1].duzensizlik
    da = calistir(fs, af).ozetler[-1].duzensizlik
    print(f"[{fs} Hz] düzensizlik normal {dn:.3f}, AF benzeri {da:.3f}")
    assert dn < 0.06 and da > 0.10


def test_duraklama(fs):
    rr = lambda i, g: 3.6 if i == 40 else 0.8
    sinyal, _ = ekg_uret(fs, 60, rr_fonk=rr, tohum=4)
    a = calistir(fs, sinyal)
    print(f"[{fs} Hz] duraklama olayları: {[(o[0], round(o[2], 2)) for o in a.olaylar]}")
    assert len(a.olaylar) == 1 and 3.4 < a.olaylar[0][2] < 3.8


if __name__ == "__main__":
    for fs in (130, 250):
        test_nabiz_ve_st(fs)
        test_duzensiz_ritim(fs)
        test_duraklama(fs)
    print("Tüm testler geçti.")
