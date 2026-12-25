# tasarim.mjs nasıl yazılır

`pen new <ad>` örnek bir dosya açar. Dosya `export default (p) => { … }` verir; her şey `p` içindedir.
Çizim döngüsü: dosyayı düzenle → `pen shot <ad>` (1-2 sn) → PNG'yi aç, bak → düzelt. Penpot açılmaz.
Çıktı `design/<ad>/cikti/` içindedir; oradaki dosyalar elle düzenlenmez.

```js
export default (p) => {
  p.ad('Randevu');                                   // Penpot dosyasının adı
  p.degisken({ renk: { ana: '#1F6F5C' }, kose: { kart: 24 } });   // '$renk.ana' diye kullanılır, Penpot'ta bağlı kalır
  p.varsayilan({ font: 'Inter', color: '#1B1F24' });
  p.stil({ baslik: { font: 'Fraunces', size: 36, weight: 600, line: 1.1, spacing: -0.8 } });
  const Etiket = p.bilesen('Etiket', (t) => p.satir({ pad: [6, 12], radius: 99, fill: '$renk.ana' }, p.yazi(t, { size: 12, color: '#FFF' })));
  p.ekran({ ad: 'Bugün', pad: [64, 20, 36], gap: 20 }, p.yazi('Bugün üç randevun var', 'baslik'), Etiket('Onaylı'));
};
```

## Öğeler
| Çağrı | Ne |
|---|---|
| `ekran({ad, w:390, h:844, yon})` | Üst kare. İçini sütun dizer; `yon: 'satir'` ya da `'serbest'` (konumu sen verirsin). `h: 'hug'` içeriğe göre uzar |
| `sutun(özellik, …çocuk)` · `satir(…)` | Esnek dizilim. Çocuklar dizi olabilir, `null`/`false` atlanır |
| `kutu(özellik, …çocuk)` | Çocuksuz: dikdörtgen. Çocuklu: serbest konumlu kare (`x`, `y`) |
| `daire({w, h})` | |
| `yazi(metin, 'stil' \| {…})` | Karışık yazı: `yazi(['3 ', {text:'randevu', weight:700}], {…})`. `\n` yeni satır |
| `resim('foto.jpg', {w, h, fit})` | Yol `tasarim.mjs`'ye göre. Kırparak doldurur (`fit:'stretch'` gerer) |
| `svg('<svg…>' \| 'ikon.svg', {w, color})` | Düzenlenebilir yollara çevrilir; `currentColor` = `color`. SVG içindeki geçişler ve `id` (katman adı) korunur. `mask`, `clip-path`, `filter`, `text` hata verir; `stroke-linejoin` Penpot'ta yoktur, köşe sivri kalır |
| `bilesen(ad, fn)` | Çağrılabilir bileşen döndürür. Aslı "Bileşenler" sayfasına, kullanımları bağlı kopya olarak yazılır |
| `degrade(açı, '#a', ['#b', 0.6], '#c')` · `isik({x: .3, y: .2, r: .8}, '#a', '#b')` | `fill` için doğrusal (CSS açısı) ve ışınsal geçiş; merkez ve yarıçap kutuya oranla, verilmezse orta ve .5. `$değişken` olur, geçişte bağ kalmaz |

Sonra yazılan öğe öncekinin üstüne boyanır, her yerde. `bilesen` birden çok değer alabilir (`(ad, svgKod, secili) => …`); farklı yapıdaki kullanım ayrı bir asıl olur.
Bir öğe tek yerde kullanılır; tekrar için fonksiyon ya da `bilesen` yaz.

## Özellikler
- **Ölçü:** `w`, `h`: sayı, `'fill'` (kalanı al), `'hug'` (içerik kadar). `minW maxW minH maxH grow ratio`.
  Verilmezse: sütunda genişlik dolar, satırda içerik kadar olur; yazı sığmazsa satır atlar.
- **Dizilim:** `gap`, `rowGap`, `pad: 16 | [dikey, yatay] | [üst, sağ, alt, sol]`, `align: start|center|end|stretch`
  (satırda varsayılan center, sütunda stretch), `justify: start|center|end|between`, `wrap`, `clip`, çocukta `self`.
- **Serbest konum:** `x y right bottom` (sayı) ya da `x: 'center'`. Dizilimin içinde verilirse akıştan çıkar.
- **Boya:** `fill: '#hex' | '#hexAA' | '$renk.ana' | degrade(…) | [üstteki, alttaki]`, `stroke: '#hex' | {color, width, style: solid|dashed|dotted, align: inner|center|outer}`,
  `radius: 16 | [sü, sa, aa, as]`, `shadow: {x, y, blur, spread, color, inner}` ya da dizi, `blur`, `bgBlur`, `opacity`, `rotate`, `blend`.
- **Yazı:** `font` (Google Fonts adı), `size weight italic line spacing align color underline strike upper stil`.
- `$değişken` her sayı ve renkte olur: `pad: [0, '$bosluk.kenar']`. Yazının varsayılan satır aralığı 1.35.
- Gölgeli ve kırpan (`clip`) kutuda gölge, taşan içeriği de izler: gölgeyi dış kutuya, `clip`'i içteki kutuya ver.
- `ad`: katman adı. Anlamlı ad ver; kopyada ve kod aktarımında görünür.

Yanlış yazılan özellik, olmayan font ya da kalınlık hatadır; mesaj yerini ve seçenekleri söyler.
`UYARI` satırı taşan, sığmayan ya da üst üste binen yazıdır: teslimden önce hepsini düzelt. Uyarı çıkmaması yetmez, PNG'ye bakılır.

## Hareket
Herhangi bir öğeye `hareket: {…}` (ya da dizi). Bak: `pen motion <ad>` → kare şeridi + `hareket.json` (kod için süre, CSS eğrisi, adımlar).

    hareket: { trigger: 'appear', from: { y: 24, opacity: 0 }, duration: 500, easing: { spring: 0.2 }, stagger: 60, targets: [kart1, kart2] }
    hareket: { trigger: 'press', to: { scale: 0.96 } }

`trigger`: hover, press, appear, scroll, loop, drag. `targets` öğe değişkenleridir (yoksa öğenin kendisi). `steps: [{at: 0…1, x, y, scale, rotate, opacity}]`,
`easing`: `'ease-out'`…, `[x1, y1, x2, y2]`, `{spring: 0…0.5}`. `look: {fill, radius…}` yalnız hover/press; `split: {by: 'word', each: 60}` yalnız appear;
Kodda yay için `playDuration` ile `cssEasing` birlikte kullanılır; `duration` yayın kendi süresidir (iOS/Flutter yayı onu ister).
`marquee`, `drag`, `range`, `direction`, `repeat`, `haptic` Penpot'taki alanlarla aynıdır. Kelime kelime yazı ve kayan şerit yalnız Penpot'ta oynar.

## Penpot'ta bakmak
`pen open <ad>` Penpot'u açar ve dosyayı yükler; bitince yazdığı `penpot down …` komutunu çalıştır. Var olan dosyanın üstüne yazmaz: kaynak değişmişse "Ad 2" açar.
Penpot'ta elle yapılan değişiklik `tasarim.mjs`'ye geri dönmez; kalıcı olacaksa kaynağa da yaz.
