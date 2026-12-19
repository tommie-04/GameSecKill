import {useEffect, useState} from 'react'
import {createRoot} from 'react-dom/client'
import {Zap, MessageCircle, X, Ticket, ArrowRight, Clock3, Send, ShoppingCart, RefreshCw, UserRound, Check} from 'lucide-react'
import './style.css'

type Skin = {id:number, name:string, price:number, rarity:string}
type Campaign = {id:number, title:string, subTitle:string, skins:Skin[], rules:string, discountValue:number, minSpend:number, minQuantity:number, beginTime:string, endTime:string, stock:number}
type SkinDetail = {skinId:number, skinName:string, price:number, rarity:string, campaigns:Campaign[]}
type Purchase = {id:string, campaign_id:number, amount:number, state:string, used_at:string|null, expires_at:string}
type Quote = {lines:{skinId:number,name:string,price:number}[], subtotal:number, discount:number, payable:number}
type SkinPurchase = {id:string,skin_ids:string,subtotal:number,discount:number,payable:number,created_at:string}
type Message = {role:'player'|'assistant', text:string}
const tabs = ['皮肤商城','限时抢券','我的订单','我的券包','购物车']
const money = (cents:number) => '¥'+(cents/100).toFixed(2).replace(/\.00$/,'')
const conversationId = crypto.randomUUID()
const account = () => localStorage.getItem('session') || ''
let sessionRequest:Promise<string>|undefined

async function session():Promise<string> {
  if (account()) return account()
  if (!sessionRequest) sessionRequest = (async()=>{
    const response = await fetch('/api/user/guest',{method:'POST'})
    const result = await response.json()
    if (!response.ok || !result.success) throw Error('游客会话创建失败')
    localStorage.setItem('session',result.data)
    return result.data as string
  })().finally(()=>{sessionRequest=undefined})
  return sessionRequest
}
async function api(path:string,body?:object) {
  const send = async() => fetch('/api'+path,{
    method:body?'POST':'GET',
    headers:{Authorization:await session(),'Content-Type':'application/json'},
    body:JSON.stringify(body)
  })
  let response = await send()
  if (response.status===401) {
    localStorage.removeItem('session')
    response=await send()
  }
  if (response.status===429) throw Error('请求过于频繁，请稍后再试')
  if (!response.ok) throw Error('服务暂时不可用')
  const result=await response.json()
  if (!result.success) throw Error(result.errorMsg)
  return result.data
}

function App() {
  const [tab,setTab]=useState(0)
  const [skins,setSkins]=useState<Skin[]>([])
  const [campaigns,setCampaigns]=useState<Campaign[]>([])
  const [skinDetail,setSkinDetail]=useState<SkinDetail|null>(null)
  const [detail,setDetail]=useState<Campaign|null>(null)
  const [orders,setOrders]=useState<Purchase[]>([])
  const [wallet,setWallet]=useState<Purchase[]>([])
  const [purchases,setPurchases]=useState<SkinPurchase[]>([])
  const [cart,setCart]=useState<number[]>([])
  const [couponId,setCouponId]=useState('')
  const [quote,setQuote]=useState<Quote|null>(null)
  const [checkoutId,setCheckoutId]=useState(crypto.randomUUID())
  const [notice,setNotice]=useState('')
  const [now,setNow]=useState(Date.now())
  const [busy,setBusy]=useState(false)
  const [pending,setPending]=useState('')
  const [chatOpen,setChatOpen]=useState(false)
  const [question,setQuestion]=useState('')
  const [messages,setMessages]=useState<Message[]>([])
  const [chatBusy,setChatBusy]=useState(false)
  const [player,setPlayer]=useState('游客')

  async function loadCatalog() {
    const [products,offers,me]=await Promise.all([api('/skins'),api('/skin-campaigns'),api('/user/me')])
    setSkins(products);setCampaigns(offers);setPlayer(me.nickName||'游客')
  }
  function error(e:unknown) {setNotice(e instanceof Error?e.message:String(e))}
  async function act(task:()=>Promise<void>) {
    setBusy(true);setNotice('')
    try {await task()} catch(e){error(e)} finally{setBusy(false)}
  }
  useEffect(()=>{
    const timer=setInterval(()=>setNow(Date.now()),1000)
    loadCatalog().catch(error)
    return ()=>clearInterval(timer)
  },[])
  useEffect(()=>{
    if (!notice) return
    const timer=setTimeout(()=>setNotice(''),4500)
    return ()=>clearTimeout(timer)
  },[notice])
  useEffect(()=>{
    if (![2,3,4].includes(tab)) return
    let live=true
    async function poll(){
      try{
        if(tab===2){const data=await api('/orders');if(live){setOrders(data);if(data.some((item:Purchase)=>item.id===pending))setPending('')}}
        if(tab===3||tab===4){const data=await api('/coupons');if(live){setWallet(data);if(data.some((item:Purchase)=>item.id===pending))setPending('')}}
        if(tab===2){const data=await api('/cart/purchases');if(live)setPurchases(data)}
      }catch(e){if(live)error(e)}
    }
    poll()
    const timer=setInterval(poll,2500)
    return ()=>{live=false;clearInterval(timer)}
  },[tab,pending])
  function updateCart(ids:number[]) {setCart(ids);setQuote(null);setCheckoutId(crypto.randomUUID())}
  function addSkin(id:number) {
    if(cart.includes(id)){setNotice('这款皮肤已在购物车');return}
    updateCart([...cart,id]);setNotice('已加入购物车')
  }
  function chooseCoupon(id:string){setCouponId(id);setQuote(null);setCheckoutId(crypto.randomUUID())}
  const selected=skins.filter(s=>cart.includes(s.id))
  const availableCoupons=wallet.filter(c=>!c.used_at)
  const campaignFor=(id:number)=>campaigns.find(c=>c.id===id)
  const request=()=>({skinIds:cart,couponId:couponId||null,checkoutId})
  async function checkout(){
    const result=await api('/cart/checkout',request())
    setNotice('模拟结算成功，实付 '+money(result.payable))
    updateCart([]);setCouponId('');setTab(2)
  }
  async function claim(c:Campaign){
    const id=await api('/skin-campaigns/'+c.id+'/claims',{})
    setPending(id);setDetail(null);setTab(2)
    setNotice('抢券申请已受理')
  }
  async function sendChat(text:string){
    const message=text.trim()
    if(!message||chatBusy)return
    setQuestion('');setChatBusy(true)
    setMessages(old=>[...old,{role:'player',text:message},{role:'assistant',text:''}])
    function append(chunk:string){
      setMessages(old=>old.map((m,i)=>i===old.length-1?{...m,text:m.text+chunk}:m))
    }
    try{
      let token=await session()
      const send=()=>fetch('/api/support/chat',{method:'POST',headers:{Authorization:token,'Content-Type':'application/json'},body:JSON.stringify({message,conversationId})})
      let response=await send()
      if(response.status===401){localStorage.removeItem('session');token=await session();response=await send()}
      if(!response.ok||!response.body)throw Error('智能客服暂时不可用')
      const reader=response.body.pipeThrough(new TextDecoderStream()).getReader()
      let buffer=''
      while(true){
        const {value,done}=await reader.read()
        if(done)break
        buffer+=(value||'').replace(/\r\n/g,'\n')
        const events=buffer.split('\n\n');buffer=events.pop()||''
        for(const event of events){
          const data=event.split('\n').filter(line=>line.startsWith('data:')).map(line=>line.slice(5).replace(/^ /,'')).join('\n')
          if(data)append(JSON.parse(data).text)
        }
      }
    }catch(e){append(e instanceof Error?e.message:'客服连接失败')}finally{setChatBusy(false)}
  }

  function offerCard(c:Campaign) {
    const active=Date.parse(c.beginTime)<=now&&Date.parse(c.endTime)>now
    const remaining=Math.max(0,Math.ceil((Date.parse(c.endTime)-now)/86400000))
    return <article className="offer" key={c.id}>
      <small>活动 {c.id} · {active?'抢购中':remaining?'即将开始':'已结束'}</small>
      <div className="discount"><Ticket size={26}/>{money(c.discountValue)}<span>优惠券</span></div>
      <h3>{c.title}</h3><p>{c.subTitle} · {c.skins.length} 款适用皮肤</p>
      <div className="offer-time"><Clock3 size={15}/> {active?'剩余 '+remaining+' 天':'以活动时间为准'} · 初始配额 {c.stock}</div>
      <button className="outline" disabled={busy} onClick={()=>act(async()=>setDetail(await api('/skin-campaigns/'+c.id)))}>活动详情</button>
      <button className="primary" disabled={!active||busy} onClick={()=>act(()=>claim(c))}>¥9.90 抢券 <ArrowRight size={16}/></button>
    </article>
  }
  return <>
    <header><div className="wrap topbar">
      <strong><Zap fill="currentColor"/>GameSecKill</strong>
      <nav>{tabs.map((t,i)=><button className={tab===i?'on':''} key={t} onClick={()=>setTab(i)}>{i===4&&<ShoppingCart size={16}/>} {t}{i===4&&cart.length>0?' '+cart.length:''}</button>)}</nav>
      <span className="player"><UserRound size={17}/>{player}</span>
    </div></header>
    <main className="wrap">
      {tab===0&&<>
        <section className="hero">
          <small>STAR RING FRONTLINE / 星环前线</small><h1>周年庆 · 星环战装</h1>
          <p>探索七款限定皮肤，抢购满减优惠。选择你的战场风格。</p>
          <button className="primary hero-button" onClick={()=>setTab(1)}>查看限时活动 <ArrowRight size={19}/></button>
        </section>
        <div className="section-head"><h2>皮肤图鉴 <small>{skins.length} 款</small></h2><button className="outline" disabled={busy} onClick={()=>act(loadCatalog)}><RefreshCw size={15}/>刷新</button></div>
        <div className="skin-grid">{skins.map((skin,i)=><article className={'skin skin-'+i} key={skin.id}>
          <div className="skin-art" style={{backgroundImage:'url(/skins/'+skin.id+'.jpg), url(/night-duelist.jpg)'}}><span>{skin.rarity}</span></div>
          <div className="skin-body"><small>NO. {skin.id}</small><h3>{skin.name}</h3><div className="price-row"><b>{money(skin.price)}</b><span>{campaigns.filter(c=>c.skins.some(s=>s.id===skin.id)).length} 项优惠</span></div>
          <div className="card-buttons"><button className="outline" disabled={busy} onClick={()=>act(async()=>setSkinDetail(await api('/skins/'+skin.id)))}>详情</button><button className="primary" onClick={()=>addSkin(skin.id)}>{cart.includes(skin.id)?<Check size={17}/>:<ShoppingCart size={17}/>} {cart.includes(skin.id)?'已加入':'加入购物车'}</button></div>
        </div></article>)}</div>
      </>}
      {tab===1&&<><div className="section-head"><h2>周年庆限时优惠 <small>4 场活动</small></h2><button className="outline" disabled={busy} onClick={()=>act(loadCatalog)}><RefreshCw size={15}/>刷新</button></div><p className="intro">每张券 ¥9.90，领取成功后付款到账，单笔皮肤结算可使用一张券。</p><div className="offers-grid">{campaigns.map(offerCard)}</div></>}
      {tab===2&&<>
        <h2>我的订单</h2>{pending&&<p className="intro">正在处理订单 {pending}…</p>}
        {!orders.length&&!purchases.length&&<div className="empty">暂无订单，去商城挑选皮肤或抢购优惠券吧。</div>}
        {orders.map(o=><article className="transaction" key={o.id}><div><small>优惠券订单 · {o.id}</small><h3>{campaignFor(o.campaign_id)?.title||'优惠券'}</h3><p>{o.state==='PENDING'?'待支付':o.state==='PAID'?'已支付':'已关闭'} · {money(o.amount||990)}</p>{o.state==='PENDING'&&<p>截止 {new Date(o.expires_at).toLocaleString()}</p>}</div>
          {o.state==='PENDING'&&<button className="primary" disabled={busy} onClick={()=>act(async()=>{await api('/orders/'+o.id+'/pay',{});setPending(o.id);setTab(3)})}>模拟支付 {money(o.amount||990)}</button>}
        </article>)}
        {purchases.map(p=><article className="transaction" key={p.id}><div><small>皮肤购物订单 · {p.id}</small><h3>{p.skin_ids.split(',').map(id=>skins.find(s=>s.id===Number(id))?.name||id).join('、')}</h3><p>原价 {money(p.subtotal)} · 优惠 {money(p.discount)} · 已结算 {money(p.payable)}</p></div></article>)}
      </>}
      {tab===3&&<><h2>我的券包</h2>{pending&&<p className="intro">正在等待发券 {pending}…</p>}{!wallet.length&&<div className="empty">暂无优惠券</div>}
        {wallet.map(c=><article className="transaction" key={c.id}><div><small>券编号 · {c.id}</small><h3>{campaignFor(c.campaign_id)?.title||'优惠券'}</h3><p>{campaignFor(c.campaign_id)?.subTitle} · {c.used_at?'已核销':'可使用'}</p></div>{!c.used_at&&<button className="primary" onClick={()=>{chooseCoupon(c.id);setTab(4)}}>去购物车使用</button>}</article>)}
      </>}
      {tab===4&&<><h2>购物车 <small>{cart.length} 款皮肤</small></h2><div className="cart-grid"><div>
        {!selected.length&&<div className="empty">购物车为空 <button className="outline" onClick={()=>setTab(0)}>去商城选皮肤</button></div>}
        {selected.map(s=><article className="transaction" key={s.id}><div><small>{s.rarity}</small><h3>{s.name}</h3><p>{money(s.price)}</p></div><button className="outline" onClick={()=>updateCart(cart.filter(id=>id!==s.id))}>移除</button></article>)}
        </div><article className="cart-summary"><h3>结算详情</h3><label>选择本人优惠券<select value={couponId} onChange={e=>chooseCoupon(e.target.value)}><option value="">不使用优惠券</option>{availableCoupons.map(c=><option key={c.id} value={c.id}>{campaignFor(c.campaign_id)?.subTitle||'优惠券'} · {c.id.slice(-6)}</option>)}</select></label>
        <div className="line"><span>商品小计</span><b>{money(quote?.subtotal??selected.reduce((a,s)=>a+s.price,0))}</b></div><div className="line"><span>优惠金额</span><b>{quote?'-'+money(quote.discount):'待计算'}</b></div><div className="line total"><span>预计实付</span><b>{quote?money(quote.payable):'—'}</b></div>
        <button className="outline" disabled={!cart.length||busy} onClick={()=>act(async()=>setQuote(await api('/cart/quote',request())))}>计算优惠</button>
        <button className="primary" disabled={!quote||busy} onClick={()=>act(checkout)}>模拟结算</button>
        </article></div></>}
    </main>
    <button className="chat-launch" aria-label="智能客服" onClick={()=>setChatOpen(!chatOpen)}>{chatOpen?<X/>:<MessageCircle/>} <span>智能客服</span></button>
    {chatOpen&&<section className="chat-panel" aria-label="智能客服"><div className="chat-head"><span><Zap size={20}/>星环客服</span><button aria-label="关闭客服" onClick={()=>setChatOpen(false)}><X/></button></div><div className="chat-history"><div className="bubble assistant">你好！我可以查询皮肤、活动规则、你的订单和优惠券到账状态。</div>
      {messages.map((m,i)=><div key={i} className={'bubble '+m.role}>{m.text||'正在查询…'}</div>)}
      {!messages.length&&<div className="suggestions">{['有哪些优惠活动？','买两款皮肤有优惠吗？','我的订单怎么样？'].map(t=><button className="outline" key={t} onClick={()=>sendChat(t)}>{t}</button>)}</div>}</div>
      <form className="chat-form" onSubmit={e=>{e.preventDefault();sendChat(question)}}><input placeholder="输入问题..." value={question} onChange={e=>setQuestion(e.target.value)} maxLength={2000}/><button className="primary" aria-label="发送" disabled={!question.trim()||chatBusy}><Send size={19}/></button></form></section>}
    {skinDetail&&<div className="shade"><section role="dialog"><button className="close" aria-label="关闭" onClick={()=>setSkinDetail(null)}><X/></button><h3>{skinDetail.skinName}</h3><p>{skinDetail.rarity} · {money(skinDetail.price)}</p><h4>适用优惠活动</h4>{skinDetail.campaigns.map(c=><p key={c.id}>{c.title} · {c.subTitle}</p>)}<button className="primary" onClick={()=>{addSkin(skinDetail.skinId);setSkinDetail(null)}}>加入购物车</button></section></div>}
    {detail&&<div className="shade"><section role="dialog"><button className="close" aria-label="关闭" onClick={()=>setDetail(null)}><X/></button><h3>{detail.title}</h3><div className="discount">{money(detail.discountValue)}</div><p>{detail.rules}</p><h4>适用皮肤</h4><p>{detail.skins.map(s=>s.name).join('、')}</p><p>开始 {new Date(detail.beginTime).toLocaleString()}</p><p>截止 {new Date(detail.endTime).toLocaleString()}</p><button className="primary" disabled={busy||Date.parse(detail.beginTime)>now||Date.parse(detail.endTime)<=now} onClick={()=>act(()=>claim(detail))}>¥9.90 抢券</button></section></div>}
    {notice&&<output>{notice}</output>}
  </>
}
createRoot(document.getElementById('root')!).render(<App/>)
