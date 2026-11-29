import asyncio, json
from playwright.async_api import async_playwright
exec(open('tests/tv_test.py').read().split('results=[]')[0].split('from playwright.async_api import async_playwright')[1])
# exatamente o JSON que a app Android envia (Shortcuts.add + LgTv.sendCinemaOps)
PHONE = {"cinema":{"ops":[{"op":"add","item":{"label":"Filmin","cat":"subscricoes","remoteId":"phone-1a2b3c4d","url":"https://filmin.pt"}},
                          {"op":"add","item":{"label":"Spotify","cat":"Música","remoteId":"phone-9","appId":"spotify-beehive"}}]}}
async def main():
    async with async_playwright() as p:
        b=await p.chromium.launch(); ctx=await b.new_context(viewport={"width":1920,"height":1080})
        await ctx.add_init_script(MOCK + "window.PalmSystem={launchParams:" + json.dumps(json.dumps(PHONE)) + "};")
        pg=await ctx.new_page(); errs=[]; pg.on("pageerror", lambda e: errs.append(str(e)))
        await pg.goto("http://localhost:8765/index.html"); await pg.evaluate("localStorage.clear()"); await pg.reload(); await pg.wait_for_function("window.__cinemaReady===true"); await pg.wait_for_timeout(300)
        r = await pg.evaluate("(()=>{const D=window.__cinema.state.data;return D.items.filter(i=>i.remoteId).map(i=>[i.label,D.categories.find(c=>c.id===i.cat).title,i.url||i.appId])})()")
        ok = r==[["Filmin","Subscrições","https://filmin.pt"],["Spotify","Música","spotify-beehive"]]
        print(("OK  " if ok else "FALHA ")+"arranque a frio com pedido do telemóvel", r, errs)
        await pg.screenshot(path="tests/s7_telemovel.png")
        await b.close()
asyncio.run(main())
