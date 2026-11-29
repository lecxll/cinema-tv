/* Cinema — Mosaico (menu de categorias + grelha), só com setas e OK. */
(function () {
  "use strict";

  var C = window.CinemaColors;
  var KEY = { LEFT: 37, UP: 38, RIGHT: 39, DOWN: 40, OK: 13, BACK: 461, ESC: 27, BACKSPACE: 8 };
  var BROWSER = "com.webos.app.browser";
  var SELF_ID = "pt.cinema.home";
  var CONFIG_REV = 4, OLD_DEFAULTS = ["cnn-portugal", "kanopy", "pluto-tv", "rtp-acores", "rtp-africa", "rtp-madeira", "rtp-mundo", "skyshowtime", "tvi-ficcao", "tvi-reality", "v", "zig-zag"];
  var STORE = "cinema.data.v2", KNOWN = "cinema.known", FOCUS = "cinema.focus";
  var COLS = 4, LONG_PRESS_MS = 700;
  var isTV = typeof window.PalmServiceBridge !== "undefined";
  var $ = function (id) { return document.getElementById(id); };

  var S = {
    data: null, installed: null, catalog: [],
    zone: "grid",            // rail | grid | move | edit | add
    cat: 1, tile: {},        // índice da categoria visível; índice do cartão por categoria
    cats: [], tiles: [],     // listas visíveis (calculadas)
    edit: null, add: null, removed: null,
    okDown: false, longFired: false, okTimer: null, lastBack: 0
  };

  /* ================= Serviços webOS ================= */
  var keep = [];
  function luna(uri, params) {
    return new Promise(function (resolve, reject) {
      if (!isTV) { reject({ errorText: "preview" }); return; }
      try {
        var bridge = new window.PalmServiceBridge();
        bridge.onservicecallback = function (msg) {
          var res;
          try { res = JSON.parse(msg); } catch (e) { res = { returnValue: false, errorText: String(msg) }; }
          if (res.returnValue === false) reject(res); else resolve(res);
        };
        keep.push(bridge); if (keep.length > 30) keep.shift();
        bridge.call(uri, JSON.stringify(params || {}));
      } catch (e) { reject({ errorText: String(e) }); }
    });
  }

  function listInstalled() {
    return luna("luna://com.webos.applicationManager/listLaunchPoints", {})
      .then(function (r) { return r.launchPoints || []; })
      .catch(function () {
        return luna("luna://com.webos.applicationManager/listApps", {}).then(function (r) { return r.apps || []; });
      })
      .then(function (list) {
        return list.filter(function (a) { return a && a.id && a.id !== SELF_ID; });
      })
      .catch(function () { return null; });
  }

  /* ================= Dados ================= */
  function getJSON(url, timeout) {
    return new Promise(function (resolve, reject) {
      var x = new XMLHttpRequest();
      x.open("GET", url, true);
      x.timeout = timeout || 4000;
      x.onload = function () {
        if (x.status === 200 || (x.status === 0 && x.responseText)) {
          try { resolve(JSON.parse(x.responseText)); } catch (e) { reject(e); }
        } else reject(new Error("HTTP " + x.status));
      };
      x.onerror = x.ontimeout = function () { reject(new Error("rede")); };
      x.send();
    });
  }

  function save() { try { localStorage.setItem(STORE, JSON.stringify(S.data)); } catch (e) {} }

  function loadData() {
    try {
      var s = localStorage.getItem(STORE);
      if (s) { var d = JSON.parse(s); if (d && d.version === 2 && (d.rev || 0) >= CONFIG_REV) return Promise.resolve(d); }
    } catch (e) {}
    return getJSON("config.json").then(function (d) {
      delete d._comment;
      // Lista antiga (antes das Subscrições/Canais): manter os atalhos que tu acrescentaste
      try {
        var old = d && s ? JSON.parse(s) : null;
        if (old && old.items) {
          var ids = {}; d.items.forEach(function (i) { ids[i.id] = 1; });
          old.items.forEach(function (i) {
            if (ids[i.id] || OLD_DEFAULTS.indexOf(i.id) >= 0) return;
            if (!d.categories.some(function (c) { return c.id === i.cat; })) i.cat = "apps";
            d.items.push(i);
          });
        }
      } catch (e) {}
      return d;
    });
  }

  function loadCatalog() {
    var local = getJSON("catalog.json").then(function (c) { return c.items || []; }).catch(function () { return []; });
    var url = window.CINEMA_CATALOG_URL;
    var remote = url ? getJSON(url + (url.indexOf("?") < 0 ? "?" : "&") + "t=" + Date.now(), 4000)
      .then(function (c) { return c.items || []; }).catch(function () { return []; }) : Promise.resolve([]);
    return Promise.all([local, remote]).then(function (r) {
      var seen = {}, out = [];
      r[1].concat(r[0]).forEach(function (it) {
        var k = norm(it.label);
        if (!seen[k]) { seen[k] = 1; out.push(it); }
      });
      return out;
    });
  }

  function norm(s) { return String(s || "").toLowerCase().trim(); }
  function uid(label) {
    var base = norm(label).normalize ? norm(label).normalize("NFD").replace(/[̀-ͯ]/g, "") : norm(label);
    base = base.replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "atalho";
    var id = base, n = 2;
    while (S.data.items.some(function (i) { return i.id === id; })) id = base + "-" + (n++);
    return id;
  }
  function catById(id) { return S.data.categories.filter(function (c) { return c.id === id; })[0]; }
  function host(url) { var m = /^https?:\/\/([^\/?#]+)/i.exec(url || ""); return m ? m[1].replace(/^www\./, "") : ""; }

  /* App instalada correspondente a um atalho (pelo ID ou pelo nome). */
  function resolveApp(item) {
    var inst = S.installed;
    if (item.appId && /^com\.(webos|palm)\./.test(item.appId)) return item.appId;
    if (!inst) return item.appId || null;
    if (item.appId && inst.some(function (a) { return a.id === item.appId; })) return item.appId;
    var names = (item.match || []).map(norm), found = null;
    names.some(function (n) {
      found = inst.filter(function (a) { return norm(a.title) === n; })[0] ||
              inst.filter(function (a) { return n.length > 2 && norm(a.title).indexOf(n) === 0; })[0];
      return !!found;
    });
    return found ? found.id : null;
  }
  function appInfo(id) { return (S.installed || []).filter(function (a) { return a.id === id; })[0]; }

  /* ================= Listas visíveis ================= */
  function computeCats() {
    var cats = [{ id: "__fav", title: "★ Favoritos", virtual: true }];
    S.data.categories.forEach(function (c) { cats.push(c); });
    var hidden = S.data.items.filter(function (i) { return i.hidden; }).length;
    if (hidden) cats.push({ id: "__hidden", title: "Escondidos (" + hidden + ")", virtual: true });
    S.cats = cats;
    if (S.cat >= cats.length) S.cat = cats.length - 1;
  }

  /* Favoritos pela ordem escolhida (favOrder); os que faltarem vão para o fim. */
  function favList() {
    var order = S.data.favOrder || [], byId = {};
    S.data.items.forEach(function (i) { byId[i.id] = i; });
    var out = [];
    order.forEach(function (id) { var i = byId[id]; if (i && i.fav && !i.hidden && out.indexOf(i) < 0) out.push(i); });
    S.data.items.forEach(function (i) { if (i.fav && !i.hidden && out.indexOf(i) < 0) out.push(i); });
    return out;
  }
  function syncFavOrder() { S.data.favOrder = favList().map(function (i) { return i.id; }); }

  function computeTiles() {
    var c = S.cats[S.cat], list;
    if (c.id === "__fav") list = favList();
    else if (c.id === "__hidden") list = S.data.items.filter(function (i) { return i.hidden; });
    else list = S.data.items.filter(function (i) { return i.cat === c.id && !i.hidden; });
    var tiles = list.map(function (item) { return { item: item }; });
    if (c.id !== "__hidden") tiles.push({ add: true });
    S.tiles = tiles;
    var t = S.tile[c.id] || 0;
    S.tile[c.id] = Math.min(t, tiles.length - 1);
  }

  function currentTile() { return S.tiles[S.tile[S.cats[S.cat].id]] || null; }
  function targetCategory() {
    var c = S.cats[S.cat];
    return c.virtual ? S.data.categories[0] : c;
  }
  function newApps() {
    if (!S.installed) return [];
    var known = getKnown();
    if (!known) return [];
    var used = {};
    S.data.items.forEach(function (i) { var id = resolveApp(i); if (id) used[id] = 1; });
    return S.installed.filter(function (a) { return known.indexOf(a.id) < 0 && !used[a.id]; });
  }
  function getKnown() { try { return JSON.parse(localStorage.getItem(KNOWN) || "null"); } catch (e) { return null; } }
  function setKnown(ids) { try { localStorage.setItem(KNOWN, JSON.stringify(ids)); } catch (e) {} }

  /* ================= Desenho ================= */
  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }

  function monogram(label) {
    var words = String(label).replace(/[^\wÀ-ÿ+ ]/g, " ").trim().split(/\s+/);
    if (words.length > 1) return (words[0][0] + words[1][0]).toUpperCase();
    var w = words[0] || "?", tail = /\d$/.test(w) ? w.slice(-1) : "";
    return (w[0] + tail).toUpperCase();
  }

  function iconSources(item) {
    var srcs = [];
    if (item.icon) srcs.push(item.icon);
    var appId = resolveApp(item), info = appId && appInfo(appId);
    if (info) { if (info.largeIcon) srcs.push(info.largeIcon); if (info.icon) srcs.push(info.icon); }
    if (item.url && !appId) {
      var h = /^https?:\/\/[^\/?#]+/i.exec(item.url);
      if (h) { srcs.push(h[0] + "/apple-touch-icon.png"); srcs.push(h[0] + "/favicon.ico"); }
    }
    return srcs;
  }

  /* Ícone num quadrado de vidro; se nenhuma imagem carregar, fica a inicial. */
  function chip(item) {
    var c = el("div", "chip", monogram(item.label));
    var srcs = iconSources(item), i = 0;
    if (!srcs.length) return c;
    var img = new Image();
    img.alt = "";
    img.onload = function () {
      if (img.naturalWidth < 16) { img.onerror(); return; }
      c.textContent = ""; c.appendChild(img);
    };
    img.onerror = function () { i++; if (i < srcs.length) img.src = srcs[i]; };
    img.src = srcs[0];
    return c;
  }

  function renderRail() {
    var host = $("cats");
    host.innerHTML = "";
    S.cats.forEach(function (c, i) {
      var hue = C.catHue(i);
      var d = el("div", "cat" + (i === S.cat ? " active" : "") + (c.virtual ? " virtual" : ""));
      var dot = el("span", "dot"); dot.style.background = "hsl(" + hue + ", 85%, 55%)";
      d.appendChild(dot);
      d.appendChild(el("span", null, c.title));
      if (i === S.cat) {
        d.style.background = C.tileGradient(hue);
        d.style.color = C.tileInk(hue);
        d.style.boxShadow = "0 10px 30px hsla(" + hue + ", 80%, 40%, 0.45)";
      }
      d.addEventListener("click", function () { S.cat = i; S.zone = "grid"; refresh(); });
      host.appendChild(d);
    });
    $("rail").classList.toggle("focus", S.zone === "rail");
  }

  function renderGrid() {
    var grid = $("grid");
    grid.innerHTML = "";
    var catId = S.cats[S.cat].id, focusIdx = S.tile[catId], nNew = newApps().length;
    S.tiles.forEach(function (t, i) {
      var d;
      if (t.add) {
        d = el("div", "tile add");
        var top = el("div", "top"); var ch = el("div", "chip", "+"); top.appendChild(ch);
        top.appendChild(el("div", "sub", "Novo"));
        d.appendChild(top);
        d.appendChild(el("div", "label", "Adicionar"));
        if (nNew) d.appendChild(el("div", "badge-new", nNew + (nNew === 1 ? " nova" : " novas")));
      } else {
        var it = t.item, hue = C.wrap(C.tileHue(i) + (it.hueShift || 0) * 30);
        t.hue = hue;
        d = el("div", "tile");
        d.style.background = C.tileGradient(hue);
        d.style.color = C.tileInk(hue);
        var top2 = el("div", "top");
        top2.appendChild(chip(it));
        top2.appendChild(el("div", "sub", it.sub || (resolveApp(it) ? "App" : it.url ? "Site" : "")));
        d.appendChild(top2);
        d.appendChild(el("div", "label", it.label));
        var missing = !resolveApp(it) && !it.url;
        if (missing) { d.style.opacity = "0.45"; d.appendChild(el("div", "flag", "FALTA")); }
        else if (!resolveApp(it) && it.url) d.appendChild(el("div", "flag", "WEB"));
      }
      if (i === focusIdx && S.zone !== "rail") {
        d.classList.add("focused");
        if (!t.add) d.style.boxShadow = "0 0 0 4px #0d0b1e, 0 0 0 9px " + C.ring(t.hue) + ", 0 0 50px " + C.ring(t.hue);
      }
      if (S.zone === "move" && i === focusIdx) d.classList.add("moving");
      d.addEventListener("mouseenter", function () { if (S.zone === "grid" || S.zone === "rail") { S.zone = "grid"; S.tile[catId] = i; refresh(true); } });
      d.addEventListener("click", function () { S.zone = "grid"; S.tile[catId] = i; activate(); });
      grid.appendChild(d);
    });
    if (S.tiles.length === 1 && S.tiles[0].add && S.cats[S.cat].id === "__fav") {
      grid.appendChild(el("div", "empty", "Ainda sem favoritos: num cartão, OK durante 1 s → Favorito."));
    }
    // deslocar para manter a fila focada visível
    var vp = $("viewport"), rowH = 172 + 24;
    var visible = Math.max(1, Math.floor((vp.clientHeight + 24) / rowH));
    var row = Math.floor((focusIdx || 0) / COLS);
    var shift = Math.max(0, row - visible + 1);
    grid.style.transform = "translateY(" + (-shift * rowH) + "px)";
  }

  function renderHead() {
    var c = S.cats[S.cat], n = S.tiles.filter(function (t) { return !t.add; }).length;
    $("catTitle").textContent = c.title.replace(/^★ /, "");
    $("catSub").textContent = n + (n === 1 ? " atalho" : " atalhos") + (c.id === "__hidden" ? " escondidos · OK 1 s para mostrar" : "");
    var t = currentTile(), now = "";
    if (S.zone === "rail") now = "→ para escolher um atalho";
    else if (!t) now = "";
    else if (t.add) { var nn = newApps().length; now = "Adicionar atalho a " + targetCategory().title + (nn ? " · " + nn + " apps novas na TV" : ""); }
    else {
      var app = resolveApp(t.item);
      now = t.item.label + " · " + (app ? "abre a app" : t.item.url ? "abre " + host(t.item.url) + " no browser" : "não instalada nesta TV");
    }
    if (S.zone === "move") now = "A mover " + t.item.label + " · setas mudam o lugar · OK termina";
    $("now").textContent = now;
    var hue = t && t.hue != null ? t.hue : C.catHue(S.cat);
    $("bg").style.background = C.background(hue);
  }

  function refresh(skipRail) {
    computeCats(); computeTiles();
    renderRail();
    renderGrid(); renderHead();
    try { localStorage.setItem(FOCUS, JSON.stringify({ cat: S.cats[S.cat].id, tile: S.tile })); } catch (e) {}
  }

  /* ================= Navegação ================= */
  function gridMove(dir) {
    var catId = S.cats[S.cat].id, n = S.tiles.length, i = S.tile[catId] || 0, col = i % COLS;
    var lastRowStart = Math.floor((n - 1) / COLS) * COLS;
    if (dir === "left") { if (col === 0) { S.zone = "rail"; return; } i--; }
    else if (dir === "right") { i = (col < COLS - 1 && i + 1 < n) ? i + 1 : i - col; }
    else if (dir === "down") { i = (i + COLS < n) ? i + COLS : (Math.floor(i / COLS) < Math.floor((n - 1) / COLS) ? n - 1 : Math.min(col, n - 1)); }
    else if (dir === "up") { i = (i - COLS >= 0) ? i - COLS : Math.min(lastRowStart + col, n - 1); }
    S.tile[catId] = i;
  }

  function railMove(dir) {
    var n = S.cats.length;
    S.cat = dir === "up" ? (S.cat - 1 + n) % n : (S.cat + 1) % n;
  }

  /* Trocar o atalho de lugar com o vizinho (modo mover). */
  function moveItem(dir) {
    var catId = S.cats[S.cat].id, i = S.tile[catId], n = S.tiles.length - (S.tiles[S.tiles.length - 1].add ? 1 : 0);
    var j = dir === "left" ? i - 1 : dir === "right" ? i + 1 : dir === "up" ? i - COLS : i + COLS;
    if (j < 0 || j >= n) return;
    var a = S.tiles[i].item, b = S.tiles[j].item, items = S.data.items;
    if (catId === "__fav") {
      syncFavOrder();
      var fo = S.data.favOrder, fa = fo.indexOf(a.id), fb = fo.indexOf(b.id);
      fo[fa] = b.id; fo[fb] = a.id;
      S.tile[catId] = j; save(); return;
    }
    var ia = items.indexOf(a), ib = items.indexOf(b);
    items[ia] = b; items[ib] = a;
    S.tile[catId] = j;
    save();
  }

  function activate() {
    var t = currentTile();
    if (!t) return;
    if (t.add) { openAdd(); return; }
    launch(t.item);
  }

  function launch(item) {
    var app = resolveApp(item);
    if (!app && !item.url) { toast(item.label + " não está instalada. Procura-a em Adicionar ou na LG Content Store."); return; }
    var target = app ? { id: app, params: item.params || {} } : { id: BROWSER, params: { target: item.url } };
    var curtain = $("curtain");
    curtain.classList.remove("open");
    setTimeout(function () {
      luna("luna://com.webos.applicationManager/launch", target)
        .then(function () { setTimeout(function () { curtain.classList.add("open"); }, 1500); })
        .catch(function (err) {
          curtain.classList.add("open");
          if (!isTV) toast("Pré-visualização: na TV abriria " + item.label + " (" + (app || item.url) + ")");
          else toast("Não foi possível abrir " + item.label + ": " + (err.errorText || "erro"));
        });
    }, 350);
    window.__lastLaunch = target;
  }

  /* ================= Menu de edição ================= */
  function openEdit() {
    var t = currentTile();
    if (!t || t.add) { if (t && t.add) openAdd(); return; }
    var it = t.item;
    S.edit = { item: it, mode: "menu", idx: 0, confirm: false };
    S.zone = "edit";
    renderEdit();
    $("editOverlay").hidden = false;
  }

  function editOptions() {
    var it = S.edit.item, e = S.edit;
    if (e.mode === "cats") {
      var opts = S.data.categories.map(function (c) {
        return { label: c.title, hint: c.id === it.cat ? "atual" : "", act: function () { setCat(c.id); } };
      });
      opts.push({ label: "+ Nova categoria…", hint: "teclado da TV", act: function () { e.mode = "newcat"; e.idx = 0; renderEdit(); } });
      opts.push({ label: "Voltar", act: function () { e.mode = "menu"; e.idx = 1; renderEdit(); } });
      return opts;
    }
    return [
      { label: "Mover", hint: "setas mudam o lugar", act: function () { closeEdit(); S.zone = "move"; refresh(true); } },
      { label: "Mudar de categoria", hint: (catById(it.cat) || {}).title || "", act: function () { e.mode = "cats"; e.idx = 0; renderEdit(); } },
      { label: it.fav ? "Tirar dos favoritos" : "Pôr nos favoritos", hint: "★", act: function () { it.fav = !it.fav; syncFavOrder(); save(); closeEdit(); toast(it.fav ? "Nos favoritos" : "Fora dos favoritos"); refresh(); } },
      { label: "Mudar cor", hint: "próxima cor da roda", act: function () { it.hueShift = ((it.hueShift || 0) + 1) % 12; save(); refresh(true); } },
      { label: "Mudar nome", hint: "teclado da TV", act: function () { e.mode = "rename"; e.idx = 0; renderEdit(); } },
      { label: it.hidden ? "Mostrar" : "Esconder", hint: it.hidden ? "volta à categoria" : "não apaga", act: function () { it.hidden = !it.hidden; save(); closeEdit(); toast(it.hidden ? it.label + " escondido (está em Escondidos)" : it.label + " visível outra vez"); refresh(); } },
      { label: e.confirm ? "Confirmar: remover" : "Remover", hint: e.confirm ? "OK outra vez" : "pede confirmação", danger: true, act: function () {
          if (!e.confirm) { e.confirm = true; renderEdit(); return; }
          removeItem(it); closeEdit();
        } },
      { label: "Cancelar", act: closeEdit }
    ];
  }

  function renderEdit() {
    var e = S.edit, it = e.item;
    $("editTitle").textContent = it.label;
    $("editSub").textContent = resolveApp(it) ? "App: " + resolveApp(it) : it.url ? it.url : "Não instalada";
    var menu = $("editMenu");
    menu.innerHTML = "";
    if (e.mode === "rename" || e.mode === "newcat") {
      var f = el("label", "field");
      f.appendChild(el("span", null, e.mode === "rename" ? "Novo nome" : "Nome da nova categoria"));
      var inp = el("input"); inp.type = "text"; inp.id = "editInput";
      inp.value = e.mode === "rename" ? it.label : "";
      f.appendChild(inp); menu.appendChild(f);
      var b = el("div", "btn", "Guardar"); b.id = "editSave"; menu.appendChild(b);
      var setF = function () {
        inp.classList.toggle("focused", e.idx === 0); b.classList.toggle("focused", e.idx === 1);
        if (e.idx === 0) inp.focus(); else inp.blur();
      };
      e.setFocus = setF; setF();
      return;
    }
    e.opts = editOptions();
    e.opts.forEach(function (o, i) {
      var d = el("div", "opt" + (o.danger ? " danger" : "") + (i === e.idx ? " focused" : ""));
      d.appendChild(el("span", null, o.label));
      if (o.hint) d.appendChild(el("span", "hint", o.hint));
      d.addEventListener("click", function () { e.idx = i; o.act(); });
      menu.appendChild(d);
    });
  }

  function editSaveText() {
    var e = S.edit, v = ($("editInput").value || "").trim();
    if (!v) { toast("Escreve um nome primeiro"); return; }
    if (e.mode === "rename") { e.item.label = v; save(); closeEdit(); refresh(); toast("Nome alterado"); return; }
    var id = uid(v);
    S.data.categories.push({ id: id, title: v });
    setCat(id);
  }

  function setCat(id) {
    var it = S.edit.item;
    it.cat = id;
    var items = S.data.items; items.splice(items.indexOf(it), 1); items.push(it);
    save(); closeEdit();
    computeCats();
    toast(it.label + " está agora em " + catById(id).title);
    refresh();
  }

  function closeEdit() {
    var inp = $("editInput"); if (inp) inp.blur();
    $("editOverlay").hidden = true;
    S.edit = null;
    if (S.zone === "edit") S.zone = "grid";
    refresh(true);
  }

  function removeItem(it) {
    var items = S.data.items, at = items.indexOf(it);
    items.splice(at, 1); save();
    if (S.removed && S.removed.timer) clearTimeout(S.removed.timer);
    S.removed = { item: it, at: at, timer: setTimeout(function () { S.removed = null; }, 10000) };
    toast(it.label + " removido · VOLTAR desfaz (10 s)", 10000);
    refresh();
  }

  function undoRemove() {
    var r = S.removed; if (!r) return false;
    clearTimeout(r.timer);
    S.data.items.splice(Math.min(r.at, S.data.items.length), 0, r.item);
    S.removed = null; save(); refresh();
    toast(r.item.label + " reposto");
    return true;
  }

  /* ================= Painel adicionar ================= */
  var TABS = ["Apps da TV", "Endereço web", "Sugestões"];

  function openAdd() {
    var fresh = newApps().map(function (a) { return a.id; });
    S.add = { tab: fresh.length || !S.installed ? (S.installed ? 0 : 1) : 0, zone: "tabs", idx: 0, fresh: fresh, list: [] };
    S.add.zone = "body";
    S.zone = "add";
    $("addCat").textContent = targetCategory().title.toUpperCase();
    $("addOverlay").hidden = false;
    if (S.installed) setKnown(S.installed.map(function (a) { return a.id; }));
    renderAdd();
    loadCatalog().then(function (c) { S.catalog = c; if (S.add && S.add.tab === 2) renderAdd(); });
  }

  function closeAdd() {
    var u = $("addUrl"), n = $("addName"); if (u) u.blur(); if (n) n.blur();
    $("addOverlay").hidden = true;
    S.add = null; S.zone = "grid";
    refresh();
  }

  function addCandidates() {
    var a = S.add;
    if (a.tab === 0) {
      if (!S.installed) return [];
      var used = {};
      S.data.items.forEach(function (i) { var id = resolveApp(i); if (id) used[id] = 1; });
      return S.installed.filter(function (x) { return !used[x.id]; })
        .sort(function (x, y) {
          var nx = a.fresh.indexOf(x.id) >= 0 ? 0 : 1, ny = a.fresh.indexOf(y.id) >= 0 ? 0 : 1;
          return nx - ny || norm(x.title).localeCompare(norm(y.title));
        })
        .map(function (x) { return { label: x.title, sub: x.id, isNew: a.fresh.indexOf(x.id) >= 0, entry: { label: x.title, appId: x.id }, icon: x.largeIcon || x.icon }; });
    }
    if (a.tab === 2) {
      var have = {}; S.data.items.forEach(function (i) { have[norm(i.label)] = 1; });
      return S.catalog.filter(function (c) { return !have[norm(c.label)]; }).map(function (c) {
        var cat = catById(c.cat);
        return { label: c.label, sub: (cat ? cat.title : targetCategory().title) + (c.url ? " · " + host(c.url) : ""), entry: c };
      });
    }
    return [];
  }

  function renderAdd() {
    var a = S.add;
    var tabs = $("addTabs"); tabs.innerHTML = "";
    TABS.forEach(function (t, i) {
      var d = el("div", "tab" + (i === a.tab ? " on" : "") + (a.zone === "tabs" && i === a.tab ? " focused" : ""), t);
      d.addEventListener("click", function () { a.tab = i; a.idx = 0; a.zone = "body"; renderAdd(); });
      tabs.appendChild(d);
    });
    var body = $("addBody"); body.innerHTML = "";
    if (a.tab === 1) {
      var f1 = el("label", "field"); f1.appendChild(el("span", null, "Endereço do site (ex.: filmin.pt)"));
      var u = el("input"); u.type = "url"; u.id = "addUrl"; u.value = a.url || ""; f1.appendChild(u);
      var f2 = el("label", "field"); f2.appendChild(el("span", null, "Nome no cartão (opcional)"));
      var n = el("input"); n.type = "text"; n.id = "addName"; n.value = a.name || ""; f2.appendChild(n);
      var b = el("div", "btn", "Adicionar"); b.id = "addSave";
      body.appendChild(f1); body.appendChild(f2); body.appendChild(b);
      body.appendChild(el("div", "note", "Escrever com o comando é lento: na app Cinema Remote do telemóvel colas o endereço e ele aparece aqui."));
      u.addEventListener("input", function () { a.url = u.value; });
      n.addEventListener("input", function () { a.name = n.value; });
      b.addEventListener("click", addFromWeb);
      var fields = [u, n, b];
      fields.forEach(function (x, i) { x.classList.toggle("focused", a.zone === "body" && a.idx === i); });
      if (a.zone === "body" && a.idx < 2) fields[a.idx].focus(); else { u.blur(); n.blur(); }
      $("addHint").textContent = "↑ ↓ muda de campo · OK no campo abre o teclado · VOLTAR fecha";
      return;
    }
    a.list = addCandidates();
    if (!a.list.length) {
      body.appendChild(el("div", "note", a.tab === 0
        ? (S.installed ? "Todas as apps da TV já estão no Cinema." : "Esta TV não deixou ler a lista de apps. Usa «Endereço web», «Sugestões» ou o telemóvel.")
        : "Não há sugestões novas. Acrescenta serviços ao catalog.json no GitHub."));
      $("addHint").textContent = "VOLTAR fecha";
      return;
    }
    a.idx = Math.min(a.idx, a.list.length - 1);
    var grid = el("div", "add-list");
    a.list.forEach(function (c, i) {
      var d = el("div", "add-item" + (a.zone === "body" && i === a.idx ? " focused" : ""));
      d.appendChild(chip({ label: c.label, icon: c.icon, url: c.entry.url }));
      var txt = el("div"); txt.style.minWidth = "0";
      txt.appendChild(el("div", "t", c.label)); txt.appendChild(el("div", "s", c.sub));
      d.appendChild(txt);
      if (c.isNew) d.appendChild(el("span", "new", "NOVA"));
      d.addEventListener("click", function () { a.idx = i; addEntry(c.entry); });
      grid.appendChild(d);
    });
    body.appendChild(grid);
    var row = Math.floor(a.idx / 3), shift = Math.max(0, row - 4);
    grid.style.transform = "translateY(" + (-shift * 108) + "px)";
    $("addHint").textContent = "OK adiciona a " + targetCategory().title + " · VOLTAR fecha";
  }

  function addEntry(entry) {
    var cat = (entry.cat && catById(entry.cat)) ? entry.cat : targetCategory().id;
    var item = { id: uid(entry.label), label: entry.label, cat: cat };
    if (entry.appId) item.appId = entry.appId;
    if (entry.match && entry.match.length) item.match = entry.match.slice();
    if (entry.url) item.url = entry.url;
    if (entry.sub) item.sub = entry.sub;
    if (entry.icon) item.icon = entry.icon;
    S.data.items.push(item); save();
    toast(item.label + " adicionado a " + catById(cat).title);
    if (S.add) renderAdd();
    return item;
  }

  function addFromWeb() {
    var a = S.add, url = (a.url || "").trim();
    if (!url) { toast("Escreve o endereço primeiro"); return; }
    if (!/^https?:\/\//i.test(url)) url = "https://" + url;
    if (!/^https?:\/\/[^\/\s]+\.[^\/\s]+/i.test(url)) { toast("Endereço inválido: " + url); return; }
    var name = (a.name || "").trim() || prettyName(host(url));
    addEntry({ label: name, url: url });
    a.url = ""; a.name = ""; a.idx = 0; renderAdd();
  }
  function prettyName(h) {
    var base = h.split(".").filter(function (p) { return ["pt", "com", "tv", "net", "org", "play", "watch"].indexOf(p) < 0; })[0] || h;
    return base.charAt(0).toUpperCase() + base.slice(1);
  }

  /* ================= Pedidos vindos do telemóvel ================= */
  function applyRemote(params) {
    if (!params) return;
    if (typeof params === "string") { try { params = JSON.parse(params); } catch (e) { return; } }
    var cmd = params.cinema;
    if (!cmd) return;
    if (typeof cmd === "string") { try { cmd = JSON.parse(cmd); } catch (e) { return; } }
    var ops = cmd.ops || [], done = [];
    ops.forEach(function (op) {
      if (op.op === "addCategory" && op.title && !S.data.categories.some(function (c) { return norm(c.title) === norm(op.title); })) {
        S.data.categories.push({ id: uid(op.title), title: op.title }); done.push("categoria " + op.title);
      } else if (op.op === "add" && op.item && op.item.label) {
        var e = op.item, cat = e.cat;
        if (cat && !catById(cat)) {
          var byTitle = S.data.categories.filter(function (c) { return norm(c.title) === norm(cat); })[0];
          if (byTitle) cat = byTitle.id;
          else { var nid = uid(cat); S.data.categories.push({ id: nid, title: cat }); cat = nid; }
        }
        var existing = S.data.items.filter(function (i) { return e.remoteId && i.remoteId === e.remoteId; })[0];
        if (existing) { existing.label = e.label; if (e.url) existing.url = e.url; if (cat) existing.cat = cat; }
        else {
          var it = addEntry({ label: e.label, url: e.url, appId: e.appId, match: e.match, cat: cat, sub: e.sub, icon: e.icon });
          if (e.remoteId) it.remoteId = e.remoteId;
        }
        done.push(e.label);
      } else if (op.op === "remove") {
        var before = S.data.items.length;
        S.data.items = S.data.items.filter(function (i) { return !((op.remoteId && i.remoteId === op.remoteId) || (op.id && i.id === op.id)); });
        if (S.data.items.length < before) done.push("removido");
      } else if (op.op === "layout") {
        // Estrelas e ordem escolhidas no telemóvel
        var favs = op.favs || [], order = op.order || {};
        if (op.favs) S.data.items.forEach(function (i) { i.fav = favs.indexOf(i.id) >= 0; });
        if (op.favs) S.data.favOrder = favs.slice();
        Object.keys(order).forEach(function (cat) {
          var ids = order[cat] || [];
          var pos = S.data.items.map(function (i, k) { return i.cat === cat ? k : -1; }).filter(function (k) { return k >= 0; });
          var group = pos.map(function (k) { return S.data.items[k]; });
          var orig = group.slice();
          group.sort(function (x, y) {
            var a = ids.indexOf(x.id), b = ids.indexOf(y.id);
            return (a < 0 ? 1e6 + orig.indexOf(x) : a) - (b < 0 ? 1e6 + orig.indexOf(y) : b);
          });
          pos.forEach(function (k, n) { S.data.items[k] = group[n]; });
        });
        if (op.lixo) {
          // Reciclagem do telemóvel: escondidos na TV; os recuperados voltam a aparecer
          var antes = S.data.phoneLixo || [];
          S.data.items.forEach(function (i) {
            if (op.lixo.indexOf(i.id) >= 0) i.hidden = true;
            else if (antes.indexOf(i.id) >= 0) i.hidden = false;
          });
          S.data.phoneLixo = op.lixo.slice();
        }
        if (op.cats) Object.keys(op.cats).forEach(function (id) {
          var it = S.data.items.filter(function (i) { return i.id === id; })[0];
          if (it && catById(op.cats[id])) it.cat = op.cats[id];
        });
        done.push("favoritos e ordem");
      } else if (op.op === "replace" && op.data && op.data.version === 2) {
        S.data = op.data; done.push("lista completa");
      } else if (op.op === "reset") {
        try { localStorage.removeItem(STORE); } catch (x) {}
        done.push("reposição");
        boot(true);
      }
    });
    if (done.length) {
      save();
      toast("Atualizado pelo telemóvel: " + done.join(", "));
      if (S.data) refresh();
    }
  }

  /* ================= Teclado / comando ================= */
  function onKeyDown(e) {
    var k = e.keyCode;
    var inInput = document.activeElement && document.activeElement.tagName === "INPUT";
    if (k === KEY.OK) {
      if (inInput) return; // o teclado da TV trata do Enter
      e.preventDefault();
      if (S.okDown) return; // repetição enquanto premido
      S.okDown = true; S.longFired = false;
      if (S.zone === "grid") {
        S.okTimer = setTimeout(function () { S.longFired = true; openEdit(); }, LONG_PRESS_MS);
      }
      return;
    }
    if (inInput && (k === KEY.LEFT || k === KEY.RIGHT || k === KEY.BACKSPACE)) return;
    var dir = k === KEY.LEFT ? "left" : k === KEY.RIGHT ? "right" : k === KEY.UP ? "up" : k === KEY.DOWN ? "down" : null;
    var back = k === KEY.BACK || k === KEY.ESC;
    if (!dir && !back) return;
    e.preventDefault();

    if (back && S.removed && S.zone !== "edit" && S.zone !== "add") { undoRemove(); return; }

    switch (S.zone) {
      case "rail":
        if (dir === "up" || dir === "down") { railMove(dir); refresh(); }
        else if (dir === "right") { S.zone = "grid"; refresh(); }
        else if (back) {
          if (Date.now() - S.lastBack < 1500) { try { window.close(); } catch (x) {} }
          else { S.lastBack = Date.now(); toast("Carrega VOLTAR outra vez para sair"); }
        }
        break;
      case "grid":
        if (dir) { gridMove(dir); refresh(S.zone !== "rail"); if (S.zone === "rail") refresh(); }
        else if (back) { S.zone = "rail"; refresh(); }
        break;
      case "move":
        if (dir) { moveItem(dir); refresh(true); }
        else if (back) { S.zone = "grid"; refresh(true); toast("Posição guardada"); }
        break;
      case "edit": editKey(dir, back); break;
      case "add": addKey(dir, back); break;
    }
  }

  function onKeyUp(e) {
    if (e.keyCode !== KEY.OK) return;
    var inInput = document.activeElement && document.activeElement.tagName === "INPUT";
    clearTimeout(S.okTimer);
    var wasDown = S.okDown;
    S.okDown = false;
    if (S.longFired) { S.longFired = false; return; }
    if (!wasDown && !inInput) return;
    if (inInput) {
      // Enter do teclado da TV: passa ao campo seguinte
      if (S.zone === "add") { S.add.idx = Math.min(S.add.idx + 1, 2); renderAdd(); }
      else if (S.zone === "edit") { S.edit.idx = 1; S.edit.setFocus(); }
      return;
    }
    e.preventDefault();
    switch (S.zone) {
      case "rail": S.zone = "grid"; refresh(); break;
      case "grid": activate(); break;
      case "move": S.zone = "grid"; refresh(true); toast("Posição guardada"); break;
      case "edit":
        if (S.edit.mode === "rename" || S.edit.mode === "newcat") {
          if (S.edit.idx === 1) editSaveText(); else { $("editInput").focus(); }
        } else S.edit.opts[S.edit.idx].act();
        break;
      case "add":
        var a = S.add;
        if (a.zone === "tabs") { a.zone = "body"; a.idx = 0; renderAdd(); }
        else if (a.tab === 1) { if (a.idx === 2) addFromWeb(); else $(a.idx === 0 ? "addUrl" : "addName").focus(); }
        else if (a.list[a.idx]) addEntry(a.list[a.idx].entry);
        break;
    }
  }

  function editKey(dir, back) {
    var e = S.edit;
    if (back) {
      if (e.mode !== "menu") { e.mode = "menu"; e.idx = 0; renderEdit(); } else closeEdit();
      return;
    }
    if (e.mode === "rename" || e.mode === "newcat") {
      if (dir === "down") e.idx = 1; else if (dir === "up") e.idx = 0;
      e.setFocus(); return;
    }
    var n = e.opts.length;
    if (dir === "down") e.idx = (e.idx + 1) % n;
    else if (dir === "up") e.idx = (e.idx - 1 + n) % n;
    if (dir === "up" || dir === "down") { e.confirm = false; renderEdit(); }
  }

  function addKey(dir, back) {
    var a = S.add;
    if (back) { closeAdd(); return; }
    if (a.zone === "tabs") {
      if (dir === "left") a.tab = (a.tab + 2) % 3;
      else if (dir === "right") a.tab = (a.tab + 1) % 3;
      else if (dir === "down") { a.zone = "body"; a.idx = 0; }
      renderAdd(); return;
    }
    if (a.tab === 1) {
      if (dir === "up") { if (a.idx === 0) a.zone = "tabs"; else a.idx--; }
      else if (dir === "down") a.idx = Math.min(a.idx + 1, 2);
      renderAdd(); return;
    }
    var n = a.list.length, i = a.idx, col = i % 3;
    if (!n) { if (dir === "up") { a.zone = "tabs"; renderAdd(); } return; }
    if (dir === "right") i = (col < 2 && i + 1 < n) ? i + 1 : i - col;
    else if (dir === "left") i = col > 0 ? i - 1 : Math.min(i + 2, n - 1);
    else if (dir === "down") i = i + 3 < n ? i + 3 : (Math.floor(i / 3) < Math.floor((n - 1) / 3) ? n - 1 : col % n);
    else if (dir === "up") { if (i < 3) { a.zone = "tabs"; renderAdd(); return; } i -= 3; }
    a.idx = i; renderAdd();
  }

  /* ================= Diversos ================= */
  var toastTimer;
  function toast(msg, ms) {
    var t = $("toast");
    t.textContent = msg; t.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.remove("show"); }, ms || 3200);
  }

  var DIAS = ["domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado"];
  var MESES = ["jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez"];
  function tick() {
    var d = new Date();
    $("clock").textContent = String(d.getHours()).padStart(2, "0") + ":" + String(d.getMinutes()).padStart(2, "0");
    $("date").textContent = DIAS[d.getDay()] + " · " + d.getDate() + " " + MESES[d.getMonth()];
  }

  function fit() {
    if (isTV) return;
    var s = Math.min(window.innerWidth / 1920, window.innerHeight / 1080);
    $("stage").style.transform = "scale(" + s + ")";
  }

  function launchParams() {
    try { return window.PalmSystem && window.PalmSystem.launchParams; } catch (e) { return null; }
  }

  function boot(reset) {
    Promise.all([loadData(), listInstalled()]).then(function (r) {
      S.data = r[0]; S.installed = r[1];
      if (S.installed && !getKnown()) setKnown(S.installed.map(function (a) { return a.id; }));
      if (!reset) {
        try {
          var f = JSON.parse(localStorage.getItem(FOCUS) || "null");
          computeCats();
          if (f) {
            S.tile = f.tile || {};
            var ci = S.cats.map(function (c) { return c.id; }).indexOf(f.cat);
            if (ci >= 0) S.cat = ci;
          }
        } catch (e) {}
      } else { S.cat = 1; S.tile = {}; }
      S.zone = "grid";
      save();
      refresh();
      applyRemote(launchParams());
      window.__cinemaReady = true;
    }).catch(function (err) { toast("Erro a arrancar: " + (err && err.message)); });
  }

  document.addEventListener("keydown", onKeyDown);
  document.addEventListener("keyup", onKeyUp);
  document.addEventListener("webOSRelaunch", function (e) { $("curtain").classList.add("open"); applyRemote(e.detail); });
  window.addEventListener("webOSRelaunch", function (e) { applyRemote(e.detail); });
  document.addEventListener("visibilitychange", function () {
    if (document.hidden) return;
    $("curtain").classList.add("open");
    listInstalled().then(function (inst) { if (inst && S.data) { S.installed = inst; refresh(); } });
  });
  window.addEventListener("resize", fit);

  // para os testes automáticos
  window.__cinema = { state: S, applyRemote: applyRemote, colors: C, refresh: refresh };

  fit(); tick(); setInterval(tick, 10000);
  boot();
})();
