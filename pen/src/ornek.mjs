// Kılavuz: pen guide · Çıktı: pen all
export default (p) => {
  p.ad('Yeni tasarım');
  p.degisken({ renk: { ana: '#1F6F5C', zemin: '#F7F5F2', yazi: '#1B1F24', soluk: '#5A6270' } });
  p.varsayilan({ font: 'Inter', color: '$renk.yazi' });
  p.stil({ baslik: { size: 32, weight: 700, line: 1.15, spacing: -0.5 }, govde: { size: 16 }, dugme: { size: 17, weight: 600, color: '#FFFFFF' } });

  const Dugme = p.bilesen('Düğme', (yazi) => p.satir({ h: 56, pad: [0, 24], radius: 16, fill: '$renk.ana', justify: 'center' }, p.yazi(yazi, 'dugme')));

  p.ekran({ ad: 'Ana ekran', fill: '$renk.zemin', pad: [64, 24, 40], gap: 16 },
    p.yazi('Başlık buraya', 'baslik'),
    p.yazi('Açıklama buraya. Yazı ekrana göre kendiliğinden satır atlar.', { stil: 'govde', color: '$renk.soluk' }),
    p.sutun({ h: 'fill' }),
    Dugme('Devam et'));
};
