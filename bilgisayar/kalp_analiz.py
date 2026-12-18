"""
Kalp İzleyici - EKG analiz motoru (Python başvuru sürümü)

Telefondaki analiz motorunun (EkgAnaliz.kt) birebir aynısıdır. Algoritmayı
bilgisayarda test etmek ve geliştirmek içindir; uygulama bunu kullanmaz.
Burada bir şey değiştirirseniz aynı değişikliği EkgAnaliz.kt'ye de yapın.

Tek kanal, herhangi bir örnekleme hızı (Polar H10: 130 Hz, ESP32 cihazı: 250 Hz).
Birim mikrovolt (µV). 1 mm EKG kağıdı = 100 µV.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from statistics import median


def ms(fs: float, milisaniye: float) -> int:
    """Milisaniyeyi örnek sayısına çevirir."""
    return max(1, round(milisaniye * fs / 1000.0))


@dataclass
class AtimOlcumu:
    izo: float          # izoelektrik hat (µV)
    j: int              # J noktası (atım dizisindeki indeks)
    st_indeks: int      # ST'nin ölçüldüğü indeks
    st: float           # ST seviyesi, izoelektrik hatta göre (µV)
    r_genlik: float     # R yüksekliği (µV)


@dataclass
class Ozet:
    ornek: int
    nabiz: float | None
    atim_sayisi: int
    kabul_edilen: int
    olcum: AtimOlcumu | None
    duzensizlik: float | None
    medyan_atim: list[float] | None = field(default=None, repr=False)


def atimi_olc(b: list[float], fs: float, nabiz: float | None) -> AtimOlcumu:
    """Medyan atımda izoelektrik hat, J noktası ve ST seviyesini bulur.
    b dizisinde R, ms(fs,200) indeksindedir."""
    r = ms(fs, 200)
    w = ms(fs, 23)                       # düzlük penceresi
    # İzoelektrik hat: R'den 120-40 ms önce en düz bölge
    en_k, en = r - ms(fs, 120), float("inf")
    for k in range(r - ms(fs, 120), r - ms(fs, 40) - w + 1):
        duzluk = sum(abs(b[k + i + 1] - b[k + i]) for i in range(w))
        if duzluk < en:
            en, en_k = duzluk, k
    izo = sum(b[en_k:en_k + w + 1]) / (w + 1)

    # eğimler µV/ms cinsinden (örnekleme hızından bağımsız)
    olcek = fs / 1000.0
    en_egim = max(abs(b[i + 1] - b[i]) * olcek for i in range(r - ms(fs, 45), r + ms(fs, 45)))
    esik = max(0.08 * en_egim, 1.0)

    # J noktası: R'den 30-100 ms sonra eğimin düştüğü ilk yer
    j = r + ms(fs, 60)
    for i in range(r + ms(fs, 30), r + ms(fs, 100)):
        if abs(b[i + 1] - b[i]) * olcek < esik:
            j = i
            break

    # ST: J + 60 ms (nabız 100'ün üstündeyse J + 40 ms)
    ekle = ms(fs, 40) if (nabiz is not None and nabiz > 100) else ms(fs, 60)
    y = ms(fs, 8)
    st_i = min(j + ekle, len(b) - 1 - y)
    st = sum(b[st_i - y:st_i + y + 1]) / (2 * y + 1) - izo
    return AtimOlcumu(izo=izo, j=j, st_indeks=st_i, st=st, r_genlik=b[r] - izo)


def korelasyon(a, b) -> float:
    n = len(a)
    ma, mb = sum(a) / n, sum(b) / n
    sab = saa = sbb = 0.0
    for x, y in zip(a, b):
        dx, dy = x - ma, y - mb
        sab += dx * dy
        saa += dx * dx
        sbb += dy * dy
    if saa <= 0 or sbb <= 0:
        return 0.0
    return sab / (saa * sbb) ** 0.5


class EkgAnaliz:
    """Örnek örnek beslenen gerçek zamanlı EKG analizcisi (tek kanal)."""

    def __init__(self, fs: float):
        self.fs = fs
        self.MA_HP = ms(fs, 300)
        self.LP = ms(fs, 23)
        self.TUREV = ms(fs, 15)
        self.MWI = ms(fs, 150)
        self.REFRAKTER = ms(fs, 250)
        self.ONCE = ms(fs, 200)
        self.SONRA = ms(fs, 400)
        self.OGRENME = ms(fs, 2000)
        self.OZET_ARALIK = ms(fs, 10_000)
        self.OZET_PENCERE = ms(fs, 30_000)
        self.TAMPON = ms(fs, 12_000)
        T = self.TAMPON
        self.n = 0
        self.ham = [0.0] * T
        self.hp = [0.0] * T
        self.lp = [0.0] * T
        self.kare = [0.0] * T
        self.mwi = [0.0] * T
        self.ma_toplam = 0.0
        self.lp_toplam = 0.0
        self.mwi_toplam = 0.0
        self.ogrenme_bas = 0
        self.ogreniyor = True
        self.ogr_max = self.ogr_toplam = 0.0
        self.ogr_hp_max = self.ogr_hp_min = 0.0
        self.kutup = 1.0
        self.spk = self.npk = 0.0
        self.qrs_icinde = False
        self.aday_max = 0.0
        self.aday_i = 0
        self.son_r = -10 ** 9
        self.bekleyen: list[tuple[int, int]] = []
        self.atimlar: list[tuple[int, int, bool, list[float]]] = []
        self.rr_listesi: list[tuple[int, int]] = []
        self.sablon: list[float] | None = None
        self.sonraki_ozet = self.OZET_ARALIK
        self.olaylar: list[tuple[str, int, float]] = []
        self.ozetler: list[Ozet] = []

    def _al(self, dizi, i):
        return dizi[i % self.TAMPON]

    def rr_ortalama(self) -> float | None:
        son = [rr for _, rr in self.rr_listesi[-8:]]
        if len(son) < 3:
            return None
        return sum(son) / len(son)

    def ornek_ekle(self, uv: float):
        n = self.n
        i = n % self.TAMPON
        self.ham[i] = uv
        self.ma_toplam += uv
        if n >= self.MA_HP:
            self.ma_toplam -= self._al(self.ham, n - self.MA_HP)
        hp = uv - self.ma_toplam / min(n + 1, self.MA_HP)
        self.hp[i] = hp
        self.lp_toplam += hp
        if n >= self.LP:
            self.lp_toplam -= self._al(self.hp, n - self.LP)
        lp = self.lp_toplam / self.LP
        self.lp[i] = lp
        d = lp - self._al(self.lp, n - self.TUREV) if n >= self.TUREV else 0.0
        k = d * d
        self.kare[i] = k
        self.mwi_toplam += k
        if n >= self.MWI:
            self.mwi_toplam -= self._al(self.kare, n - self.MWI)
        m = max(self.mwi_toplam, 0.0) / self.MWI
        self.mwi[i] = m
        self.n = n + 1

        if self.ogreniyor:
            self._ogren(n, m, hp)
        else:
            self._algila(n, m)
            if n - self.son_r > 5 * self.fs and n - self.ogrenme_bas > 5 * self.fs:
                self._ogrenmeye_basla(n)

        self._bekleyenleri_isle()
        if self.n >= self.sonraki_ozet:
            self.sonraki_ozet += self.OZET_ARALIK
            self._ozet_uret()

    def _ogrenmeye_basla(self, n):
        self.ogreniyor = True
        self.ogrenme_bas = n
        self.ogr_max = self.ogr_toplam = 0.0
        self.ogr_hp_max = self.ogr_hp_min = 0.0
        self.qrs_icinde = False

    def _ogren(self, n, m, hp):
        if n - self.ogrenme_bas < self.MA_HP:
            return
        self.ogr_max = max(self.ogr_max, m)
        self.ogr_toplam += m
        self.ogr_hp_max = max(self.ogr_hp_max, hp)
        self.ogr_hp_min = min(self.ogr_hp_min, hp)
        if n - self.ogrenme_bas >= self.OGRENME:
            adet = self.OGRENME - self.MA_HP
            self.spk = 0.5 * self.ogr_max
            self.npk = 0.5 * self.ogr_toplam / adet
            self.kutup = 1.0 if self.ogr_hp_max >= -self.ogr_hp_min else -1.0
            self.ogreniyor = False

    def _esik(self, n) -> float:
        esik = self.npk + 0.25 * (self.spk - self.npk)
        rr = self.rr_ortalama()
        if rr is not None and n - self.son_r > 1.66 * rr:
            esik *= 0.5
        return esik

    def _algila(self, n, m):
        if not self.qrs_icinde:
            if m > self._esik(n) and n - self.son_r > self.REFRAKTER:
                self.qrs_icinde = True
                self.aday_max, self.aday_i = m, n
            else:
                m1, m2 = self._al(self.mwi, n - 1), self._al(self.mwi, n - 2)
                if m1 > m2 and m1 >= m:
                    self.npk = 0.125 * m1 + 0.875 * self.npk
            return
        if m > self.aday_max:
            self.aday_max, self.aday_i = m, n
        if m < 0.5 * self.aday_max or n - self.aday_i > ms(self.fs, 300):
            self.qrs_icinde = False
            bas = max(self.aday_i - ms(self.fs, 190), n - self.TAMPON + 1, 0)
            r, en = bas, -float("inf")
            for k in range(bas, self.aday_i + 1):
                v = self.kutup * self._al(self.hp, k)
                if v > en:
                    en, r = v, k
            if r - self.son_r <= self.REFRAKTER:
                return
            self.spk = 0.125 * self.aday_max + 0.875 * self.spk
            rr = r - self.son_r if self.son_r >= 0 else 0
            if rr > 3.0 * self.fs:
                self.olaylar.append(("duraklama", r, rr / self.fs))
            self.son_r = r
            self.bekleyen.append((r, rr))
            if rr > 0:
                self.rr_listesi.append((r, rr))
                sinir = r - 120 * self.fs
                while self.rr_listesi and self.rr_listesi[0][0] < sinir:
                    self.rr_listesi.pop(0)

    def _pr_seviyesi(self, r) -> float:
        """R'den 70 ms önceki (PR aralığı) ortalama gerilim: atımın taban çizgisi."""
        m, y = r - ms(self.fs, 70), ms(self.fs, 15)
        return sum(self._al(self.ham, k) for k in range(m - y, m + y + 1)) / (2 * y + 1)

    def _bekleyenleri_isle(self):
        # Bir atım, kendisinden sonraki atım da görülünce işlenir: iki atımın PR
        # noktaları arasından geçen doğru çıkarılarak solunum kaynaklı taban
        # kayması temizlenir (ST ölçümü için önemli).
        while (len(self.bekleyen) >= 2
               and self.n - 1 >= self.bekleyen[0][0] + self.SONRA):
            r, rr = self.bekleyen.pop(0)
            r2 = self.bekleyen[0][0]
            if r - self.ONCE - ms(self.fs, 100) < self.n - self.TAMPON:
                continue
            p1, p2 = self._pr_seviyesi(r), self._pr_seviyesi(r2)
            egim = (p2 - p1) / (r2 - r)
            pencere = [self._al(self.ham, k) - (p1 + egim * (k - r))
                       for k in range(r - self.ONCE, r + self.SONRA + 1)]
            self.atimlar.append((r, rr, self._kabul_mu(rr, pencere), pencere))
            sinir = self.n - self.OZET_PENCERE
            while self.atimlar and self.atimlar[0][0] < sinir:
                self.atimlar.pop(0)

    def _kabul_mu(self, rr, pencere) -> bool:
        fs = self.fs
        if rr <= 0 or rr < 0.3 * fs or rr > 2.0 * fs:
            return False
        son = [x for _, x in self.rr_listesi[-9:-1]]
        if len(son) >= 4 and rr < 0.8 * median(son):
            return False
        if self.sablon is not None:
            a0, a1 = self.ONCE - ms(fs, 75), self.ONCE + ms(fs, 315)
            if korelasyon(pencere[a0:a1], self.sablon[a0:a1]) < 0.9:
                return False
        return True

    def _ozet_uret(self):
        fs = self.fs
        sinir = self.n - self.OZET_PENCERE
        son = [a for a in self.atimlar if a[0] >= sinir]
        rr_ort = self.rr_ortalama()
        nabiz = 60.0 * fs / rr_ort if rr_ort else None
        kabul = [a[3] for a in son if a[2]]
        if len(kabul) < 8 and (self.sablon is None or len(son) >= 8 and len(kabul) < 0.3 * len(son)):
            # şablon yok ya da şablon artık uymuyor (ör. elektrot yeri değişti): yeniden kur
            kabul = [a[3] for a in son if 0.3 * fs <= a[1] <= 2.0 * fs]
        olcum = medyan_atim = None
        if len(kabul) >= 8:
            medyan_atim = [median(col) for col in zip(*kabul)]
            self.sablon = medyan_atim
            olcum = atimi_olc(medyan_atim, fs, nabiz)
        self.ozetler.append(Ozet(
            ornek=self.n, nabiz=nabiz, atim_sayisi=len(son),
            kabul_edilen=len(kabul) if olcum else 0, olcum=olcum,
            duzensizlik=self._duzensizlik(), medyan_atim=medyan_atim))

    def _duzensizlik(self) -> float | None:
        rr = [x for _, x in self.rr_listesi]
        if len(rr) < 40:
            return None
        farklar = [abs(rr[i] - rr[i - 1]) for i in range(1, len(rr))]
        return median(farklar) / (sum(rr) / len(rr))
