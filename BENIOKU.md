# Pastel Tavla

Pastel Blok, Pastel Sudoku ve Pastel Satranç ile aynı 7 temayı kullanan tavla oyunu. Android 13 ve üzeri.

## Modlar
- **Bilgisayara karşı:** Kolay, Orta, Zor.
- **İki kişi:** Aynı telefonda sırayla.
- **Online:** Oda kur (4 haneli kod), koda katıl ya da rastgele rakip bul. Rakibin attığı zar ve oynadığı pullar canlı görünür.
  Rövanşlarda maç skoru devam eder. Rakip oyundan çıkarsa ya da 90 saniyeden uzun bağlantısız kalırsa oyunu kazanırsın.

## Kurallar
- Açılışta iki taraf birer zar atar; büyük atan iki zarı birlikte oynayarak başlar.
- Çift zarda 4 hamle. Mümkün olan en çok zarı kullanmak zorunlu; tek zar oynanabiliyorsa büyüğü oynanır.
- Kırılan pul bara gider, önce oradan girilmesi gerekir. Kapalı haneye (2+ rakip pulu) gidilemez.
- Tüm pullar evdeyken toplanır; büyük zarla, daha geride pul yoksa en uzaktaki pul toplanabilir.
- Rakip hiç pul toplayamadan biterse **mars** (2 puan).

## Oynanış
Zar Atı'a bas (ya da tahtaya dokun), pulu seç, işaretli haneye dokun. Hamleler bitince **Bitir**.
Tur bitmeden **Geri Al** ile adımlar geri alınabilir.

## Yıldızlar
Bilgisayarı yenmek: Kolay +1, Orta +2, Zor +3; mars ile +1 daha. Online galibiyet +3, mars ile +4.

## Dosyalar
- `Tavla.kt` – kurallar, hamle üretimi, yapay zekâ
- `TavlaGame.kt` – oyun durumu, tur geçmişi, kayıt
- `Net.kt` – Firebase bağlantısı, oda ve eşleşme
- `OnlineTavla.kt` – online tur eşitlemesi
- `TavlaView.kt` – menüler, tahta, zarlar, paneller
- `Palette.kt`, `Profile.kt`, `Sounds.kt`
