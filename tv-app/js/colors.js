/* Roda de 12 cores complementares: vizinhos lado a lado são opostos (180°),
   vizinhos em cima/baixo ficam a 120° (tríade). */
(function (root) {
  "use strict";

  var GRID_ORDER = [0, 180, 30, 210, 120, 300, 150, 330, 240, 60, 270, 90];
  var CAT_ORDER = [45, 225, 0, 180, 120, 300, 90, 270, 30, 210, 150, 330];

  function wrap(h) { return ((h % 360) + 360) % 360; }

  function hslToRgb(h, s, l) {
    s /= 100; l /= 100;
    var a = s * Math.min(l, 1 - l);
    function f(n) {
      var k = (n + h / 30) % 12;
      return l - a * Math.max(-1, Math.min(k - 3, Math.min(9 - k, 1)));
    }
    return [f(0), f(8), f(4)];
  }

  function luminance(rgb) {
    var v = rgb.map(function (x) { return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4); });
    return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
  }

  function contrast(l1, l2) {
    var a = Math.max(l1, l2), b = Math.min(l1, l2);
    return (a + 0.05) / (b + 0.05);
  }

  var DARK = "#14121c", DARK_L = luminance([0x14 / 255, 0x12 / 255, 0x1c / 255]);

  /* Cor do texto (branco ou escuro) que se lê melhor sobre a cor de fundo. */
  function ink(h, s, l) {
    var L = luminance(hslToRgb(h, s, l));
    return contrast(L, 1) >= contrast(L, DARK_L) ? "#ffffff" : DARK;
  }

  /* Gradiente de um cartão com tom h. Pontos usados para medir contraste: 52% → 30%. */
  var TILE = { s1: 85, l1: 52, s2: 80, l2: 30, mid: 42 };
  function tileGradient(h) {
    return "linear-gradient(135deg, hsl(" + wrap(h) + ", " + TILE.s1 + "%, " + TILE.l1 + "%) 0%, hsl(" +
      wrap(h + 25) + ", " + TILE.s2 + "%, " + TILE.l2 + "%) 100%)";
  }
  function tileInk(h) { return ink(wrap(h), TILE.s1, TILE.mid); }
  function ring(h) { return "hsl(" + wrap(h + 180) + ", 95%, 62%)"; }

  function tileHue(index, base) { return wrap(GRID_ORDER[index % 12] + (base || 0) + Math.floor(index / 12) * 15); }
  function catHue(index) { return wrap(CAT_ORDER[index % 12] + Math.floor(index / 12) * 15); }

  function background(h) {
    return "radial-gradient(60% 80% at 90% 5%, hsla(" + wrap(h) + ", 70%, 28%, 0.85) 0%, transparent 60%), " +
      "radial-gradient(55% 70% at 5% 100%, hsla(" + wrap(h + 180) + ", 70%, 22%, 0.8) 0%, transparent 60%), " +
      "linear-gradient(135deg, #0b0d22 0%, #0d0b1e 55%, #140a18 100%)";
  }

  root.CinemaColors = {
    GRID_ORDER: GRID_ORDER, CAT_ORDER: CAT_ORDER, TILE: TILE,
    wrap: wrap, hslToRgb: hslToRgb, luminance: luminance, contrast: contrast, ink: ink,
    tileGradient: tileGradient, tileInk: tileInk, ring: ring, tileHue: tileHue, catHue: catHue,
    background: background, DARK: DARK
  };
})(typeof window !== "undefined" ? window : globalThis);
