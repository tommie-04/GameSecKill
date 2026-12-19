import {useEffect, useState} from 'react'
import {createRoot} from 'react-dom/client'
import {Zap, MessageCircle, X, Ticket, ArrowRight, Clock3, Send} from 'lucide-react'
import './style.css'

type Campaign = {id:number, skinId:number, skinName:string, rules:string, discountValue:number, beginTime:string, endTime:string}
type Purchase = {id:string, campaign_id:number, state:string, used_at:string|null, expires_at:string}
const tabs = ['限时抢购','我的订单','我的券包']
const account = () => localStorage.getItem('session') || ''
const conversationId = crypto.randomUUID()

async function api(path:string, body?:object) {
  const response = await fetch('/api'+path, {
    method: body ? 'POST':'GET',
    headers: {Authorization:account(), 'Content-Type':'application/json'},
    body:JSON.stringify(body)
  })
  if (response.status === 401) {
    localStorage.removeItem('session')
    throw Error('请先登录')
  }
  if (response.status === 429) throw Error('请求过于频繁，请稍后再试')
  if (!response.ok) throw Error('服务暂时不可用')
  const result = await response.json()
  if (!result.success) throw Error(result.errorMsg)
  return result.data
}

function App() {
  const [tab, setTab] = useState(0)
  const [modal,setModal] = useState('')
  const [games,setGames] = useState<Campaign[]>([])
  const [selectedSkin,setSelectedSkin] = useState<number|null>(null)
  const [visibleCampaigns,setVisibleCampaigns] = useState<Campaign[]>([])
  const [detail,setDetail] = useState<Campaign|null>(null)
  const [orders,setOrders] = useState<Purchase[]>([])
  const [phone,setPhone] = useState('')
  const [code,setCode] = useState('')
  const [notice,setNotice] = useState('')
  const [now,setNow] = useState(Date.now())
  const [question,setQuestion] = useState('')
  const [answer,setAnswer] = useState('')
  const [busy,setBusy] = useState(false)
  const [pending,setPending] = useState('')

  function error(e:Error) {
    setNotice(e.message)
    if (e.message === '请先登录') {
      setOrders([])
      setPending('')
      setAnswer('')
      setTab(0)
      setModal('登录')
    }
  }
  async function act(task:()=>Promise<void>) {
    setBusy(true)
    setNotice('')
    try { await task() } catch(e) { error(e as Error) }
    finally { setBusy(false) }
  }
  useEffect(()=>{
    const timer = setInterval(()=>setNow(Date.now()),1000)
    api('/skin-campaigns').then(setGames).catch(error)
    return ()=>clearInterval(timer)
  },[])
  useEffect(()=>{
    if (!notice) return
    const timer = setTimeout(()=>setNotice(''),4000)
    return ()=>clearTimeout(timer)
  },[notice])
  useEffect(()=>{
    if (!tab || !account()) return
    let active = true
    async function refresh() {
      const items:Purchase[] = await api(tab===1?'/orders':'/coupons')
      if (!active) return
      setOrders(items)
      if (items.some(item=>item.id===pending)) setPending('')
    }
    let timer:number
    async function poll() {
      try {
        await refresh()
      } catch (err) {
        if (active) error(err as Error)
      }
      if (active && pending) timer = window.setTimeout(poll, 2500)
    }
    poll()
    return ()=>{ active=false; clearTimeout(timer) }
  },[tab,pending,modal])

  async function selectSkin(skinId:number|null) {
    if (skinId === null) setVisibleCampaigns([])
    else {
      const skin = await api('/skins/'+skinId)
      setVisibleCampaigns(skin.campaigns)
    }
    setSelectedSkin(skinId)
  }

  function navigate(index:number) {
    if(index && !account()) return setModal('登录')
    if(index!==tab) setOrders([])
    setTab(index)
  }

  async function chat() {
    setAnswer('')
    const response = await fetch('/api/support/chat',{
      method:'POST',headers:{Authorization:account(),'Content-Type':'application/json'},
      body:JSON.stringify({message:question,conversationId})
    })
    if (!response.ok || !response.body) throw Error('客服暂时离线')
    const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
    let buffer=''
    while(true) {
      const {value, done}=await reader.read()
      if(done) break
      const lines=(buffer+value).split(/\r?\n/)
      buffer=lines.pop()!
      for (const line of lines) if(line.startsWith('data:')) setAnswer(a=>a+line.slice(5))
    }
  }
  return <>
    <header><div className="wrap flex items-center justify-between">
      <strong><Zap fill="currentColor"/>GameSecKill</strong>
      <nav>{tabs.map((t,i)=><button className={tab===i?'on':''} key={t} onClick={()=>navigate(i)}>{t}</button>)}</nav>
      <button className="outlineBtn" onClick={()=>account()?act(async()=>{
        await api('/user/logout',{}); localStorage.removeItem('session'); setPending(''); setAnswer(''); setQuestion(''); navigate(0); setNotice('已退出登录')
      }):setModal('登录')}>{account()?'退出登录':'登录'}</button>
    </div></header>
    <main className="wrap">
    {tab===0 ? <>
      <section className="hero">
        <small>星环前线　/　周年庆典</small>
        <h1>星轨守望者</h1>
        <p>限时抢购皮肤代金券，支付后发放至我的券包。</p>
        <a href="#offers">查看活动 <ArrowRight size={18}/></a>
      </section>
      <h2 id="offers">限时抢购</h2>
      <div className="flex flex-wrap gap-2 mb-4">
        <button className="outlineBtn" disabled={busy} onClick={()=>act(()=>selectSkin(null))}>全部皮肤</button>
        {[...new Map(games.map(g=>[g.skinId,g.skinName]))].map(([id,name])=>
          <button key={id} className={'outlineBtn '+(selectedSkin===id?'on':'')} disabled={busy} onClick={()=>act(()=>selectSkin(id))}>{name}</button>)}
      </div>
      <div className="grid gap-4 md:grid-cols-3">{(selectedSkin===null?games:visibleCampaigns).map((g,i)=>{
        const seconds=Math.max(0,Math.floor((Date.parse(g.endTime)-now)/1000))
        const available=seconds>0 && Date.parse(g.beginTime)<=now
        return <article key={g.id} className={'tone'+i%3}>
          <small>星环前线</small><h3>{g.skinName}</h3>
          <div className="amount"><Ticket/> ¥{g.discountValue/100} <span>皮肤代金券</span></div>
          <p>{g.rules}</p>
          <div className="timer"><Clock3 size={15}/>{available?'剩余 '+Math.floor(seconds/86400)+' 天 '+new Date(seconds*1000).toISOString().slice(11,19):seconds?'即将开始':'活动已结束'}</div>
          <button className="outlineBtn" disabled={busy} onClick={()=>act(async()=>{
            setDetail(await api('/skin-campaigns/'+g.id))
          })}>活动详情</button>
          <button disabled={!available||busy} onClick={()=>account()?act(async()=>{
            const id=await api('/skin-campaigns/'+g.id+'/claims',{})
            setPending(id); navigate(1)
          }):setModal('登录')}>¥9.90　立即抢购</button>
        </article>
      })}</div>
    </>:<>
      <h2>{tabs[tab]}</h2>
      {pending&&<p>{tab===1?'正在创建订单':'已支付，发券中'} · {pending}</p>}
      {!orders.length&&!pending&&<p>暂无记录</p>}
      {orders.map(item=><article key={item.id} className="mb-4">
        <h3>{games.find(g=>g.id===item.campaign_id)?.skinName} · 皮肤代金券</h3>
        <p>编号 {item.id}</p>
        {tab===1 ? item.state==='PENDING'?<>
          <p>支付截止 {new Date(item.expires_at).toLocaleString()}</p>
          <button disabled={busy} onClick={()=>act(async()=>{
            await api('/orders/'+item.id+'/pay',{}); setPending(item.id); navigate(2)
          })}>模拟支付 ¥9.90</button>
        </>:item.state==='PAID'?'已支付':'已关闭'
        :item.used_at?'已核销':<button disabled={busy} onClick={()=>act(async()=>{
          await api('/coupons/'+item.id+'/redeem',{}); setOrders(await api('/coupons')); setNotice('核销成功')
        })}>核销优惠券</button>}
      </article>)}
    </>}
    </main>
    <button className="chat" aria-label="智能客服" onClick={()=>setModal(account()?'智能客服':'登录')}><MessageCircle/></button>
    {detail&&<div className="shade"><section role="dialog">
      <button className="float-right" aria-label="关闭" onClick={()=>setDetail(null)}><X/></button>
      <h3>{detail.skinName} · 皮肤代金券</h3>
      <div className="amount">¥{detail.discountValue/100}</div>
      <p>{detail.rules}</p>
      <p>活动开始 {new Date(detail.beginTime).toLocaleString()}</p>
      <p>活动截止 {new Date(detail.endTime).toLocaleString()}</p>
    </section></div>}
    {modal&&<div className="shade"><section role="dialog">
      <button className="float-right" aria-label="关闭" onClick={()=>setModal('')}><X/></button>
      <h3>{modal}</h3>
      {modal==='登录'?<>
        <input placeholder="手机号码" value={phone} onChange={e=>setPhone(e.target.value)}/>
        <div className="flex gap-2"><input className="min-w-0" placeholder="验证码" value={code} onChange={e=>setCode(e.target.value)}/>
          <button disabled={busy} onClick={()=>act(async()=>{
            await api('/user/code?phone='+encodeURIComponent(phone),{}); setNotice('请在用户服务本地日志查看验证码')
          })}>获取验证码</button></div>
        <button className="primary" disabled={busy} onClick={()=>act(async()=>{
          localStorage.setItem('session',await api('/user/login',{phone,code})); setModal(''); setCode('')
        })}>登录</button></>:<>
        <p className="whitespace-pre-wrap">{answer||'可以问我活动规则、订单状态和优惠券到账情况。'}</p>
        <input placeholder="输入你的问题" value={question} onChange={e=>setQuestion(e.target.value)}/>
        <button className="primary" disabled={!question||busy} onClick={()=>act(chat)}><Send size={16}/>发送</button>
      </>}
    </section></div>}
    {notice&&<output>{notice}</output>}
  </>
}
createRoot(document.getElementById('root')!).render(<App/>)
