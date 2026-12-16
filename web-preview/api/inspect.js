const {load}=require("cheerio");
const robotsParser=require("robots-parser");
const profiles=require("../profiles.json");
const slots={0:["KuManga","kumanga.com"],1:["Manga Oni","manga-oni.com"],2:["MangaVault","mangavault.lat"],4:["MangaDex","mangadex.org"],5:["Uchuujin Mangas","uchuujinmangas.com"],11:["ZonaTMO","zonatmo.org"],12:["WEBTOON","webtoons.com"],13:["MGeko","mgeko.cc"],14:["NovelCool","novelcool.com"]};
const endpoint="https://vclpxaaxlmaienligjsb.supabase.co/functions/v1/freemanga-catalog";
const ua="FreeMangaDiagnostics/1.0";
const host=u=>u.hostname.toLowerCase().replace(/^www\./,"");
function parsed(value,base){try{const u=new URL(value,base);return u.protocol==="https:"&&(!u.port||u.port==="443")&&!u.username&&!u.password?u:null}catch{return null}}
const same=(u,domain)=>u&&host(u)===domain;
class Diagnostic extends Error{constructor(status,message,http=null){super(message);this.status=status;this.http=http}}
async function bounded(r,limit){
 const chunks=[];let size=0;const reader=r.body?.getReader();if(!reader)return "";
 try{for(;;){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>limit)throw new Diagnostic("ERROR","Response size limit");chunks.push(Buffer.from(value))}}finally{await reader.cancel().catch(()=>{})}
 return Buffer.concat(chunks).toString("utf8");
}
async function request(url,accept,limit=8_000_000,allowRedirect=false,authorize=null,chain=[]){
 let r;try{r=await fetch(url,{redirect:"manual",signal:AbortSignal.timeout(4500),headers:{"User-Agent":ua,Accept:accept}})}
 catch(e){throw new Diagnostic("ERROR","Network, DNS, TLS or timeout: "+(e.cause?.code||e.name))}
 if(r.headers.get("cf-mitigated")==="challenge"){await r.body?.cancel();throw new Diagnostic("BLOCKED","Cloudflare challenge",r.status)}
 if([401,402,403,407,429,451].includes(r.status)){await r.body?.cancel();throw new Diagnostic("BLOCKED","HTTP "+r.status,r.status)}
 if(r.status>=300&&r.status<400){
  const target=parsed(r.headers.get("location"),url);await r.body?.cancel();
  const from=parsed(url);
  const detail=target?target.hostname+target.pathname:"missing or invalid target";
  if(!target||!from||!allowRedirect||host(target)!==host(from)||chain.length>=3||chain.includes(target.href))
   throw new Diagnostic("REDIRECT","Redirect stopped: "+detail,r.status);
  if(/\/(?:login|signin|auth|captcha|verify|challenge|age-verification)(?:\/|$)/i.test(target.pathname))
   throw new Diagnostic("BLOCKED","Redirect to access verification",r.status);
  if(authorize)await authorize(target);
  return request(target.href,accept,limit,true,authorize,[...chain,url]);
 }
 if(!r.ok){await r.body?.cancel();throw new Diagnostic("ERROR","HTTP "+r.status,r.status)}
 const body=await bounded(r,limit);
 if(/cf-chl-|<title>\s*(?:just a moment|access denied|captcha)/i.test(body))throw new Diagnostic("BLOCKED","Access challenge",r.status);
 return {body,http:r.status,finalUrl:url,redirects:chain.length};
}
const robotsCache=new Map();
async function permitted(u){
 const origin=u.origin;
 let p=robotsCache.get(origin);
 if(!p||Date.now()-p.time>300000){
   const robotsUrl=origin+"/robots.txt";let data;
   try{data=await request(robotsUrl,"text/plain",512000,true)}
   catch(e){if(e.http===404||e.http===410)data={body:""};else throw new Diagnostic("UNVERIFIED","Robots policy unavailable: "+e.message,e.http)}
   p={time:Date.now(),parser:robotsParser(robotsUrl,data.body)};
   if(robotsCache.size>24)robotsCache.clear();robotsCache.set(origin,p);
 }
 if(p.parser.isAllowed(u.href,ua)===false)throw new Diagnostic("BLOCKED","Publisher robots.txt disallows this path");
}
async function publicGet(u,domain,accept){
 if(!same(u,domain))throw new Diagnostic("ERROR","Unexpected source host");
 await permitted(u);return request(u.href,accept,8_000_000,true,permitted);
}
const count=v=>{const n=Number(v);return Number.isInteger(n)&&n>0&&n<=100000?n:null};
const number=v=>{if(v==null||!String(v).trim().match(/^\d+(?:[.,]\d+)?$/))return null;return Number(String(v).replace(",","."))};
function parseSeries(html,url,name){
 const $=load(html);$("script,iframe,object,embed,aside,[role=advertisement]").remove();
 const p=profiles[name], domain=host(url), items=new Map(), id=u=>u.searchParams.get("title_no")||u.searchParams.get("titleId");
 const title=$(p.title).first().text().trim();
 let expected=count($("[data-total-chapters],[data-chapter-count]").first().attr("data-total-chapters")||$("[data-total-chapters],[data-chapter-count]").first().attr("data-chapter-count"));
 if(name==="ZonaTMO"){const s=$(".zt-hd__stats li").filter((i,e)=>/Capítulos/i.test($(e).find("span").text())).first().find("b").text();expected=count(s)||expected; $("h2,h3").each((i,e)=>{const m=$(e).text().trim().match(/^capítulos\s+(\d+)$/i);if(m)expected=count(m[1])})}
 $("a[href]").each((i,e)=>{
  const a=$(e),u=parsed(a.attr("href"),url.href);if(!same(u,domain)||u.pathname===url.pathname&&u.search===url.search)return;
  u.hash="";let n=null;
  if(name==="ZonaTMO"){if(!/^\/view_uploads\/\d+\/?$/.test(u.pathname))return;n=number(a.closest("[data-chapter-number]").attr("data-chapter-number"))}
  else if(name==="WEBTOON"){if(!u.pathname.endsWith("/viewer")||!id(url)||id(u)!==id(url))return;n=number(u.searchParams.get("episode_no"))}
  else {
   const sameSeries=u.pathname.startsWith(url.pathname.replace(/\/$/,"")+"/");
   const context=p.rows&&a.closest(p.rows).length||a.parents().slice(0,3).toArray().some(v=>/chapter|episode|capitulo/i.test($(v).attr("class")||""))||(name==="Manga Oni"&&a.find(".entry-title .timeago[data-num]").length>0);
   if(!sameSeries&&!context)return;
   const t=a.find(".chapter-title,.episode-title,.chapternum,.chapter-name,.chapter-number").first().text().trim()||a.attr("title")||a.text().trim();
   const row=a.closest("[data-num],[data-chapterno],[data-chapter-number],[data-chapter]");
   const marked=(String(a.attr("title")||"")+" "+t).match(/(?:chapter|chap\.?|cap[ií]tulo|cap\.?|episodio|episode|episódio)\s*[-:#]?\s*(\d+(?:[.,]\d+)?)/i);
   const path=u.pathname.match(/(?:chapter|capitulo|episode|episodio)[-_ /](\d+(?:[.,]\d+)?)/i);
   n=number(marked?.[1]||path?.[1]||row.attr("data-num")||row.attr("data-chapterno")||row.attr("data-chapter-number")||row.attr("data-chapter")||(context?t:null)||(sameSeries?u.pathname.split("/").pop():null));
  }
  if(n!==null)items.set(u.href,{number:n,url:u.href,volume:number(a.closest("[data-volume]").attr("data-volume"))||0});
 });
 const chapters=[...items.values()].sort((a,b)=>a.volume-b.volume||a.number-b.number);
 return {title,expected,chapters};
}
function manifest(html,base,name){
 const $=load(html);$("aside,nav,footer,script,iframe,[role=advertisement],.ads,.advertisement").remove();
 const e=$("[data-page-count],[data-total-pages]").first();
 const expected=count(e.attr("data-page-count")||e.attr("data-total-pages"));
 let found=0,rejected=0;
 $(profiles[name].images).each((i,node)=>{
  const a=$(node);
  const ok=["data-url","data-original","data-lazy-src","data-src","src"].some(k=>{
   const raw=a.attr(k);if(!raw)return false;
   const u=parsed(raw,base);if(!u||!u.hostname.includes(".")||!/[a-z]$/i.test(u.hostname)||/\.(local|localhost|internal|test|invalid)$/i.test(u.hostname))return false;
   return !/placeholder|no-cover/i.test(u.pathname)&&!/(?:^|\/)(?:blank|spacer|loading|transparent|pixel|placeholder|no-image)(?:[-_][^.]*)?\.[a-z0-9]+$/i.test(u.pathname)
  });if(ok)found++;else rejected++;
 });
 const reason=!found?"No recognized page images":rejected?"Unresolved page images":expected!==null&&expected!==found?"Count mismatch":found>1000?"Manifest limit":expected===null?"Published page count absent":null;
 return {status:reason?"UNVERIFIED":"OK",found,rejected,expected,reason,imagesDownloaded:0};
}
async function mangaDex(work,report){
 const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
 const id=new URL(work.url).pathname.split("/")[2];if(!uuid.test(id))throw new Diagnostic("ERROR","Invalid manga ID");
 const api=async p=>JSON.parse((await publicGet(new URL("https://api.mangadex.org"+p),"api.mangadex.org","application/json")).body);
 const feed=await api("/manga/"+id+"/feed?limit=100&order%5Bchapter%5D=asc");
 const data=Array.isArray(feed.data)?feed.data:[];const chapter=data.find(c=>uuid.test(c.id)&&c.attributes?.pages>0&&!c.attributes?.externalUrl);
 report.index={status:data.length?"OK":"EMPTY",found:data.length,expected:feed.total??null,complete:feed.total===data.length};
 if(!chapter)return;
 report.sample={number:chapter.attributes.chapter??null};
 const meta=await api("/chapter/"+chapter.id);const expected=meta.data?.attributes?.pages;
 if(meta.data?.attributes?.externalUrl)throw new Diagnostic("BLOCKED","External reader");
 const m=await api("/at-home/server/"+chapter.id+"?forcePort443=true");
 const base=parsed(m.baseUrl);const firstParty=base&&(base.hostname==="mangadex.org"||base.hostname.endsWith(".mangadex.org"));
 const list=m.chapter?.data;const valid=Array.isArray(list)&&list.length>0&&list.length<=1000&&list.every(x=>typeof x==="string"&&/^[A-Za-z0-9_.-]{1,255}$/.test(x)&&x!=="."&&x!=="..");
 report.manifest={status:valid&&firstParty&&expected===list.length?"OK":"UNVERIFIED",found:Array.isArray(list)?list.length:0,expected:expected??null,reason:!firstParty?"Delivery node not supported by Android":!valid?"Invalid manifest":expected!==list.length?"Count mismatch":null,imagesDownloaded:0};
}
module.exports=async(req,res)=>{
 res.setHeader("Cache-Control","no-store");const id=String(req.query.source??"");if(!Object.hasOwn(slots,id))return res.status(400).json({error:"Unknown source"});
 const [name,domain]=slots[id], report={source:name,mode:"live read-only manifest diagnostic",index:null,manifest:null,imagesDecoded:0,stage:"snapshot"};
 try{
  const snap=JSON.parse((await request(endpoint+"?source="+id,"application/json")).body);
  if(snap.source!==name||!Array.isArray(snap.works))throw new Diagnostic("ERROR","Snapshot identity mismatch");
  const selected=req.query.work?String(req.query.work):null;
  const w=snap.works.find(v=>v.source===name&&same(parsed(v.url),domain)&&(!selected||v.url===selected)&&!(name==="KuManga"&&/^\/manga\/(?:c|leer|reader|chapter)\/.+/i.test(parsed(v.url).pathname)));
  if(!w)throw new Diagnostic("EMPTY","No matching snapshot work");
  report.work={title:w.title,url:w.url};report.stage="chapter index";
  if(name==="MangaDex"){await mangaDex(w,report);return res.json(report)}
  const u=parsed(w.url);
  const series=await publicGet(u,domain,"text/html");const idx=parseSeries(series.body,parsed(series.finalUrl)||u,name);
  report.seriesTransport={http:series.http,redirects:series.redirects};
  report.index={status:idx.chapters.length?"OK":"EMPTY",title:idx.title,found:idx.chapters.length,expected:idx.expected,complete:idx.expected!==null&&idx.expected===idx.chapters.length,chapterNumbers:idx.chapters.slice(0,100).map(c=>c.number)};
  if(name==="MangaVault"){
   const $=load(series.body);const nodes=$("a[href]").filter((i,e)=>/^\s*(?:cap[ií]tulo|cap\.?|chapter)\s*\d/i.test($(e).text().trim())).toArray();
   const headings=$("h1,h2,h3,h4").map((i,e)=>$(e).text().trim()).get().filter(v=>/cap[ií]tulos/i.test(v)).slice(0,5);
   report.vaultLayout={headings,chapterLabels:nodes.length,examples:nodes.slice(0,3).map(e=>({classes:$(e).attr("class")||"",pathShape:(parsed($(e).attr("href"),series.finalUrl)?.pathname||"").split("/").map(p=>p.length>24?":slug":p.replace(/[0-9a-f]{8,}/gi,":id").replace(/\d+/g,":n")).join("/"),parents:$(e).parents().slice(0,4).map((i,p)=>({tag:p.tagName,classes:($(p).attr("class")||"").slice(0,160)})).get()})),islands:$("astro-island").map((i,e)=>($(e).attr("component-url")||"").split("/").pop()).get().slice(0,12)};
   return res.json(report);
  }
  if(name==="Manga Oni"){
   const $=load(series.body);
   report.oniLayout=$("[data-chapter-number],[data-chapter],[data-num],[data-chapterno]").slice(0,12).map((i,e)=>{
    const n=$(e);const parents=n.parents().slice(0,3).map((j,p)=>({tag:p.tagName,classes:$(p).attr("class")||""})).get();
    const anchors=n.is("a")?n.add(n.find("a")):n.find("a").add(n.closest("a[href]"));
    return {tag:e.tagName,classes:n.attr("class")||"",attributeNames:Object.keys(e.attribs||{}),parents,
      anchors:anchors.map((j,a)=>{const raw=$(a).attr("href")||"";const u=parsed(raw,series.finalUrl);return {attributeNames:Object.keys(a.attribs||{}),hrefType:!raw?"missing":raw.startsWith("#")?"fragment":raw.startsWith("javascript:")?"javascript":u?(same(u,domain)?"same-host":"external"):"invalid",path:u&&same(u,domain)?u.pathname.replace(/\d+/g,":id").slice(0,120):null}}).get(),
      controls:n.find("button").map((j,a)=>({attributeNames:Object.keys(a.attribs||{})})).get()};
   }).get();
   report.scriptSignals={publicJsonScripts:$("script[type='application/json'],script[type='application/ld+json']").length,tsReader:$("script:not([src])").toArray().some(e=>/\bts_reader\.run\s*\(/.test($(e).text()))};
  }
  if(!idx.chapters.length){
   const $=load(series.body);const all=$("a[href]").toArray();
   const signals={anchors:all.length,chapterLabels:0,chapterContainers:$(profiles[name].rows).length,iframes:$("iframe[src]").length,scripts:$("script[src]").length,numberedRows:$("[data-chapter-number],[data-chapter],[data-num]").length};
   for(const a of all){if(/(?:cap[ií]tulo|chapter|episodio)\s*[\d]/i.test($(a).text().trim()))signals.chapterLabels++}
   report.layoutSignals=signals;return res.json(report)
  }
  const chapter=idx.chapters[0];report.sample={number:chapter.number};report.stage="chapter manifest";
  const page=await publicGet(parsed(chapter.url),domain,"text/html");report.readerTransport={http:page.http,redirects:page.redirects};report.manifest=manifest(page.body,page.finalUrl||chapter.url,name);
  if(name==="KuManga"||name==="Manga Oni"){
   const $=load(page.body);
   const imgs=$("img").toArray();
   const counts={};for(const e of imgs){const a=$(e);const key=(a.attr("class")||"(none)").slice(0,100);counts[key]=(counts[key]||0)+1}
   report.readerLayout={title:$("title").first().text().trim().slice(0,120),finalPath:parsed(page.finalUrl)?.pathname.replace(/\d+/g,":id"),images:imgs.length,classes:counts,iframes:$("iframe[src]").length,noscript:$("noscript").length,canvas:$("canvas").length,loginForms:$("input[type=password]").length,readerContainers:$("[id*=reader], [class*=reader], [id*=lector], [class*=lector]").length, imageParents:imgs.slice(0,12).map(e=>({attributes:Object.keys(e.attribs||{}),parents:$(e).parents().slice(0,3).map((i,p)=>({tag:p.tagName,id:$(p).attr("id")||"",classes:($(p).attr("class")||"").slice(0,100)})).get()})),tsReader:$("script:not([src])").toArray().some(e=>/\bts_reader\.run\s*\(/.test($(e).text()))};
  }
  report.stage="complete";return res.json(report);
 }catch(e){report.failure={status:e.status||"ERROR",reason:String(e.message||"Unexpected response").slice(0,180),http:e.http??null};return res.json(report)}
};
