# pen

Penpot dosyasını koddan çizer ve PNG'sini **Penpot açmadan** üretir. Penpot'un kendi dosya kurucusu ve
çizim motoru (render-wasm) Node içinde çalışır; sunucu, tarayıcı ve veritabanı gerekmez.

    npm install && ./engine/derle.sh   # motoru Penpot dalından derler
    node bin/pen.mjs help              # KILAVUZ.md: tasarım nasıl yazılır
    npm test

Motorun kaynağı Penpot'ta `library/offline/`. `engine/` içindeki derlenmiş dosyalar depoya konmaz. Lisans MPL-2.0.
