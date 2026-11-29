import asyncio, json, sys
from playwright.async_api import async_playwright

MOCK = r"""
window.__launched = [];
window.__installed = [
 {id:'netflix', title:'Netflix', icon:'/x/netflix.png'},
 {id:'youtube.leanback.v4', title:'YouTube'},
 {id:'com.disney.disneyplus-prod', title:'Disney+'},
 {id:'amazon', title:'Prime Video'},
 {id:'rtp.play.app', title:'RTP Play'},
 {id:'com.webos.app.livetv', title:'Live TV'},
 {id:'com.webos.app.browser', title:'Web Browser'},
 {id:'spotify-beehive', title:'Spotify'},
 {id:'com.rakuten.tv', title:'Rakuten TV'}
];
window.PalmServiceBridge = function(){ var self=this; this.call=function(uri,p){ p=JSON.parse(p);
  var res={returnValue:true};
  if(uri.indexOf('listLaunchPoints')>=0) res.launchPoints=window.__installed.slice();
  if(uri.indexOf('/launch')>=0) window.__launched.push(p);
  setTimeout(function(){ self.onservicecallback(JSON.stringify(res)); },5); }; };
"""
results=[]
def check(name, cond, info=""):
    results.append((name, bool(cond), info)); print(("OK  " if cond else "FALHA ")+name+("  "+str(info) if info else ""))

async def press(pg, key, n=1):
    for _ in range(n):
        await pg.keyboard.press(key); await pg.wait_for_timeout(30)

async def ok(pg): await pg.keyboard.press("Enter"); await pg.wait_for_timeout(500)
async def okLong(pg):
    await pg.keyboard.down("Enter"); await pg.wait_for_timeout(900); await pg.keyboard.up("Enter"); await pg.wait_for_timeout(200)

async def st(pg, expr): return await pg.evaluate(expr)

async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch()
        ctx = await b.new_context(viewport={"width":1920,"height":1080})
        await ctx.add_init_script(MOCK)
        pg = await ctx.new_page()
        errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
        await pg.goto("http://localhost:8765/index.html"); await pg.evaluate("localStorage.clear()")
        await pg.reload(); await pg.wait_for_function("window.__cinemaReady===true"); await pg.wait_for_timeout(400)
        await pg.screenshot(path="tests/s1_inicio.png")

        S="window.__cinema.state"
        cat = await st(pg, S+".cats["+S+".cat].id")
        check("arranca na 1.ª categoria real (Streaming)", cat=="subscricoes", cat)
        nums = await st(pg, "Array.from(document.querySelectorAll('.tile')).some(t=>/^\\s*\\d+\\s*$/.test(t.querySelector('.sub')?.textContent||''))")
        check("cartões sem números", not nums)

        # Navegação: pior caso só com setas (BFS no grafo de teclas do próprio app)
        worst = await pg.evaluate("""() => {
          const S = window.__cinema.state;
          // simula estados (zona, cat, tile) chamando as mesmas regras via teclas reais seria lento; mede pelo modelo
          const cats = S.cats.length; let worst = 0, where='';
          const sizes = S.cats.map((c,ci)=>{ const prev=S.cat; S.cat=ci; return null; });
          return null; }""")
        # medição real: para cada categoria e cartão, contar toques a partir do arranque (Streaming, cartão 0) com BFS sobre teclas reais
        dist = await pg.evaluate("""async () => {
          const S = window.__cinema.state;
          const key = (k) => { document.dispatchEvent(new KeyboardEvent('keydown',{keyCode:k,bubbles:true})); };
          const snap = () => JSON.stringify([S.zone, S.cat, S.tile[S.cats[S.cat].id]||0]);
          const restore = (s) => { const [z,c,t]=JSON.parse(s); S.zone=z; S.cat=c; S.tile={}; S.tile[window.__cinema.state.cats[c]?.id]=t; };
          const start = snap(); const seen = {}; seen[start]=0; let q=[start];
          while(q.length){ const nq=[]; for(const s of q){ for(const k of [37,38,39,40]){ restore(s); 
                const before = S.cats.length; window.__dispatch(k); const n=snap(); if(!(n in seen)){ seen[n]=seen[s]+1; nq.push(n);} } } q=nq; }
          let worst=0, at=''; for(const s in seen){ const [z]=JSON.parse(s); if(z==='grid' && seen[s]>worst){worst=seen[s]; at=s;} }
          return {worst, at, states:Object.keys(seen).length};
        }""") if False else None
        bfs = await pg.evaluate("""() => {
          const S = window.__cinema.state;
          const key = (k) => { const e = new KeyboardEvent('keydown', {bubbles:true}); Object.defineProperty(e,'keyCode',{get:()=>k}); document.dispatchEvent(e); };
          const snap = () => JSON.stringify({z:S.zone, c:S.cat, t:S.tile});
          const id = () => JSON.stringify([S.zone, S.cat, S.tile[S.cats[S.cat].id]||0]);
          const restore = (s) => { const o = JSON.parse(s); S.zone=o.z; S.cat=o.c; S.tile=o.t; window.__cinema.refresh(); S.tile=JSON.parse(s).t; };
          S.zone='grid'; S.cat=1; S.tile={}; window.__cinema.refresh();
          const start = snap(); const dist = {}; dist[id()] = 0; let q=[[start,0,[]]]; const paths={};
          while (q.length) { const nq=[]; for (const [s,d,p] of q) for (const k of [37,38,39,40]) { restore(s); key(k); const i=id(); if (!(i in dist)) { dist[i]=d+1; paths[i]=p.concat(k); nq.push([snap(), d+1, p.concat(k)]); } } q=nq; }
          let worst=0, at=''; let sum=0, n=0;
          for (const i in dist) { const a=JSON.parse(i); if (a[0]!=='grid') continue; n++; sum+=dist[i]; if (dist[i]>worst){worst=dist[i]; at=i;} }
          restore(start);
          return {worst, at, path: paths[at], n, avg: sum/n};
        }""")
        check("todos os cartões alcançáveis só com setas", bfs["n"] >= 46, f"{bfs['n']} posições")
        check("pior caso ≤ 8 setas (+OK = 9 toques)", bfs["worst"] <= 8, f"pior: {bfs['worst']} setas até {bfs['at']} via {bfs['path']}")
        print(f"     média: {bfs['avg']:.1f} setas")
        # Abrir app (Netflix: Streaming, 1.º cartão)
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';S.cat=1;S.tile={subscricoes:0};})()")
        await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowLeft"); await pg.wait_for_timeout(50)
        await ok(pg)
        l = await st(pg, "window.__launched.slice(-1)[0]")
        check("OK abre a app Netflix", l and l.get("id")=="netflix", l)

        # Site (RTP1 em Diretos RTP) abre no browser
        await pg.keyboard.press("ArrowLeft"); await press(pg,"ArrowDown",2); await pg.keyboard.press("ArrowRight")
        cur = await st(pg, S+".cats["+S+".cat].id")
        await pg.evaluate("window.__cinema.state.tile.canais=0")
        await ok(pg)
        l = await st(pg, "window.__launched.slice(-1)[0]")
        check("RTP1 abre no browser da TV", cur=="canais" and l["id"]=="com.webos.app.browser" and "rtp1" in l["params"]["target"], l)

        # Correspondência pelo nome: RTP Play (TV Portuguesa) → app 'rtp.play.app'
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';S.cat=S.cats.findIndex(c=>c.id==='apps');S.tile={apps:1};})()")
        await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowLeft"); await ok(pg)
        l = await st(pg, "window.__launched.slice(-1)[0]")
        check("RTP Play encontrada pelo nome e aberta como app", l["id"]=="rtp.play.app", l)

        # Contraste de todos os cartões
        bad = await pg.evaluate("""(()=>{const C=window.CinemaColors;const out=[];for(let i=0;i<24;i++){for(let s=0;s<12;s++){const h=C.wrap(C.tileHue(i)+s*30);
            const L=C.luminance(C.hslToRgb(h,C.TILE.s1,C.TILE.mid));const ink=C.tileInk(h);
            const Li= ink==='#ffffff'?1:C.luminance([0x14/255,0x12/255,0x1c/255]);const cr=C.contrast(L,Li);if(cr<4.5)out.push([h,cr.toFixed(2),ink]);}}return out})()""")
        check("texto legível em todas as cores (contraste ≥ 4,5:1)", not bad, bad[:5])
        adj = await pg.evaluate("(()=>{const C=window.CinemaColors;let ok=true;for(let i=0;i<12;i++){if(i%4<3){const d=Math.abs(C.tileHue(i)-C.tileHue(i+1));const dd=Math.min(d,360-d);if(dd<120)ok=false;} if(i+4<12){const d=Math.abs(C.tileHue(i)-C.tileHue(i+4));if(Math.min(d,360-d)<90)ok=false;}}return ok})()")
        check("vizinhos lado a lado ≥120° e em cima/baixo ≥90° na roda", adj)

        await pg.screenshot(path="tests/s2_tv.png")

        # Editar: OK longo → menu
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';S.cat=1;S.tile={subscricoes:1};})()")
        await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowLeft")
        await okLong(pg)
        vis = await st(pg, "!document.getElementById('editOverlay').hidden")
        check("OK longo abre o menu de edição", vis)
        await pg.screenshot(path="tests/s3_editar.png")
        launches_before = await st(pg, "window.__launched.length")
        check("OK longo não abre a app", launches_before==3, launches_before)
        # Favorito: opção índice 2
        await press(pg,"ArrowDown",2); await ok(pg)
        fav = await st(pg, "window.__cinema.state.data.items.find(i=>i.id==='prime-video').fav")
        # prime video já era favorito -> fica false
        check("alternar favorito", fav is False, fav)
        # Mover: Prime Video (índice 1) para a direita
        await okLong(pg); await ok(pg)  # Mover
        z = await st(pg, S+".zone"); 
        await pg.keyboard.press("ArrowRight"); await ok(pg)
        order = await st(pg, "window.__cinema.state.data.items.filter(i=>i.cat==='subscricoes').map(i=>i.id)")
        check("mover troca o lugar", z=="move" and order[2]=="prime-video", order)
        # Mudar categoria → Grátis
        await okLong(pg); await pg.keyboard.press("ArrowDown"); await ok(pg)
        names = await st(pg, "Array.from(document.querySelectorAll('#editMenu .opt span:first-child')).map(x=>x.textContent)")
        gi = names.index("Sem subscrições")
        await press(pg,"ArrowDown",gi); await ok(pg)
        c = await st(pg, "window.__cinema.state.data.items.find(i=>i.id==='prime-video').cat")
        check("mudar de categoria", c=="gratis", c)
        # Esconder e mostrar
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';S.cat=1;S.tile={subscricoes:0};})()")
        await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowLeft")
        await okLong(pg); await press(pg,"ArrowDown",5); await ok(pg)
        h = await st(pg, "window.__cinema.state.data.items.find(i=>i.id==='netflix').hidden")
        hc = await st(pg, "window.__cinema.state.cats.some(c=>c.id==='__hidden')")
        check("esconder cria a categoria Escondidos", h is True and hc)
        # Remover com confirmação e desfazer
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';S.cat=1;S.tile={subscricoes:0};})()")
        await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowLeft")
        first = await st(pg, "window.__cinema.state.tiles[0].item.id")
        await okLong(pg); await press(pg,"ArrowDown",6); await ok(pg)
        still = await st(pg, f"!!window.__cinema.state.data.items.find(i=>i.id==='{first}')")
        await ok(pg)
        gone = await st(pg, f"!window.__cinema.state.data.items.find(i=>i.id==='{first}')")
        check("remover pede confirmação", still and gone)
        await pg.keyboard.press("Escape"); await pg.wait_for_timeout(200)
        back = await st(pg, f"!!window.__cinema.state.data.items.find(i=>i.id==='{first}')")
        check("VOLTAR desfaz a remoção", back)

        # Apps novas: instalar 'Filmin' e abrir Adicionar
        await pg.evaluate("window.__installed.push({id:'com.filmin.app',title:'Filmin'})")
        await pg.evaluate("document.dispatchEvent(new Event('visibilitychange'))"); await pg.wait_for_timeout(300)
        badge = await st(pg, "document.querySelector('.badge-new')?.textContent||''")
        check("app nova detetada no cartão Adicionar", "1 nova" in badge, badge)
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';S.cat=1;S.tile={subscricoes:S.tiles.length-1};})()")
        await ok(pg)
        addvis = await st(pg, "!document.getElementById('addOverlay').hidden")
        firstAdd = await st(pg, "document.querySelector('.add-item .t')?.textContent")
        check("Adicionar abre com a app nova em primeiro", addvis and firstAdd=="Filmin", firstAdd)
        await pg.screenshot(path="tests/s4_adicionar.png")
        await ok(pg)
        added = await st(pg, "window.__cinema.state.data.items.find(i=>i.appId==='com.filmin.app')")
        check("adicionar app da TV", added and added["cat"]=="subscricoes", added)
        # Endereço web
        await pg.keyboard.press("ArrowUp"); await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowDown")
        await pg.wait_for_timeout(100)
        await pg.keyboard.type("mubi.com"); await pg.wait_for_timeout(100)
        await pg.evaluate("document.activeElement.blur()")
        await pg.keyboard.press("ArrowDown"); await pg.keyboard.press("ArrowDown"); await pg.wait_for_timeout(100)
        await pg.evaluate("document.activeElement && document.activeElement.blur()")
        await ok(pg)
        web = await st(pg, "window.__cinema.state.data.items.find(i=>i.url==='https://mubi.com')")
        check("adicionar endereço web (nome automático)", web and web["label"]=="Mubi", web)
        await pg.screenshot(path="tests/s5_web.png")
        # Sugestões
        await pg.keyboard.press("ArrowUp"); await pg.keyboard.press("ArrowUp"); await pg.keyboard.press("ArrowRight"); await pg.keyboard.press("ArrowDown"); await pg.wait_for_timeout(300)
        sug = await st(pg, "Array.from(document.querySelectorAll('.add-item .t')).map(x=>x.textContent)")
        check("sugestões do catálogo (sem as já existentes)", "Crunchyroll" in sug and "MUBI" not in sug and "Filmin" not in sug, sug[:6])
        await pg.keyboard.press("Escape"); await pg.wait_for_timeout(200)

        # Pedido do telemóvel (webOSRelaunch)
        await pg.evaluate("""document.dispatchEvent(new CustomEvent('webOSRelaunch',{detail:{cinema:{ops:[
            {op:'add',item:{label:'Canal Teste',url:'https://exemplo.pt',cat:'Documentários',remoteId:'r1'}}]}}}))""")
        await pg.wait_for_timeout(200)
        r = await st(pg, "(()=>{const S=window.__cinema.state;const i=S.data.items.find(x=>x.remoteId==='r1');return i&&[i.label,S.data.categories.find(c=>c.id===i.cat).title]})()")
        check("telemóvel adiciona atalho e cria categoria", r==["Canal Teste","Documentários"], r)
        await pg.evaluate("document.dispatchEvent(new CustomEvent('webOSRelaunch',{detail:{cinema:{ops:[{op:'remove',remoteId:'r1'}]}}}))")
        r2 = await st(pg, "!window.__cinema.state.data.items.find(x=>x.remoteId==='r1')")
        check("telemóvel remove atalho", r2)

        # Persistência
        cnt = await st(pg, "window.__cinema.state.data.items.length")
        await pg.reload(); await pg.wait_for_function("window.__cinemaReady===true")
        cnt2 = await st(pg, "window.__cinema.state.data.items.length")
        check("alterações ficam guardadas após reiniciar", cnt==cnt2 and cnt2>33, (cnt,cnt2))

        # Voltar no menu e sair
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.zone='grid';})()")
        await pg.keyboard.press("Escape"); z = await st(pg, S+".zone")
        check("VOLTAR na grelha vai para o menu", z=="rail")
        # wrap no menu
        await pg.evaluate("(()=>{const S=window.__cinema.state;S.cat=0;})()"); await pg.keyboard.press("ArrowUp")
        c = await st(pg, S+".cat"); n = await st(pg, S+".cats.length")
        check("menu dá a volta (↑ no topo vai para o fim)", c==n-1, (c,n))
        # Estrelas e ordem vindas do telemóvel
        await pg.evaluate("""window.__cinema.applyRemote({cinema:{ops:[{op:'layout',favs:['sic','tvi','hulu'],order:{subscricoes:['peacock','hbo-max']}}]}})""")
        favs = await st(pg, "(()=>{const S=window.__cinema.state;S.cat=0;window.__cinema.refresh();return S.tiles.filter(t=>t.item).map(t=>t.item.id)})()")
        check("favoritos na ordem do telemóvel", favs==['sic','tvi','hulu'], favs)
        sub = await st(pg, "window.__cinema.state.data.items.filter(i=>i.cat==='subscricoes').map(i=>i.id).slice(0,2)")
        check("ordem das Subscrições vinda do telemóvel", sub==['peacock','hbo-max'], sub)
        await pg.evaluate("""window.__cinema.applyRemote({cinema:{ops:[{op:'layout',lixo:['tv-em-direto']}]}})""")
        h1 = await st(pg, "window.__cinema.state.data.items.find(i=>i.id==='tv-em-direto').hidden")
        await pg.evaluate("""window.__cinema.applyRemote({cinema:{ops:[{op:'layout',lixo:[]}]}})""")
        h2 = await st(pg, "window.__cinema.state.data.items.find(i=>i.id==='tv-em-direto').hidden")
        check("Reciclagem do telemóvel esconde e recupera na TV", h1 is True and h2 is False, (h1,h2))
        await pg.evaluate("""window.__cinema.applyRemote({cinema:{ops:[{op:'layout',cats:{'youtube':'canais'}}]}})""")
        check("mudar de categoria a partir do telemóvel", (await st(pg, "window.__cinema.state.data.items.find(i=>i.id==='youtube').cat"))=='canais')
        canais = await st(pg, "window.__cinema.state.data.items.filter(i=>i.cat==='canais'&&i.id!=='youtube').map(i=>i.label).join('|')")
        check("Canais PT = TDT", canais=="RTP1|RTP2|SIC|TVI|RTP Notícias|RTP Memória|ARTV", canais)
        # Migração de uma lista antiga (com Streaming) mantém atalhos acrescentados
        await pg.evaluate("""localStorage.setItem('cinema.data.v2', JSON.stringify({version:2,categories:[{id:'streaming',title:'Streaming'}],items:[{id:'netflix',label:'Netflix',cat:'streaming'},{id:'filmin',label:'Filmin',cat:'streaming',url:'https://filmin.pt'}]}))""")
        await pg.reload(); await pg.wait_for_function("window.__cinemaReady===true"); await pg.wait_for_timeout(300)
        cats = await st(pg, "window.__cinema.state.data.categories.map(c=>c.title)")
        fil = await st(pg, "(window.__cinema.state.data.items.find(i=>i.id==='filmin')||{}).cat")
        check("migração: novas categorias", cats==['Subscrições','Sem subscrições','Canais PT','Apps PT','Sistema'], cats)
        check("migração: Filmin acrescentado mantém-se (em Apps PT)", fil=='apps', fil)
        check("Subscrições: top 10 pela ordem", (await st(pg, "window.__cinema.state.data.items.filter(i=>i.cat==='subscricoes').map(i=>i.label).slice(0,10).join('|')"))=="Netflix|Prime Video|HBO Max|Disney+|Tencent Video|iQIYI|JioHotstar|Paramount+|Hulu|Peacock")
        check("sem erros de JavaScript", not errs, errs[:3])
        await pg.screenshot(path="tests/s6_final.png")
        await b.close()
    fails=[r for r in results if not r[1]]
    print(f"\n{len(results)-len(fails)}/{len(results)} testes passaram")
asyncio.run(main())
