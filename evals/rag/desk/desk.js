const $ = sel => document.querySelector(sel)
const esc = v => String(v ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const {rows,mode,docs} = data
const trial = mode==='trial', blind = mode==='blind', formal = mode==='audit'
const types = {single_fact:'单片段事实',concept_explain:'概念解释',multi_evidence:'多证据综合',applied_table_code:'实验应用',multi_turn:'多轮追问',partial_evidence:'部分依据',conflict_version:'版本冲突',no_evidence:'无依据'}
const tips = {
 single_fact:'对照原文，确认答对了所问内容，关键条件也没有漏掉。',
 concept_explain:'同义表达可以接受。重点看概念、适用条件有没有改变。',
 multi_evidence:'逐段比对。每段的必要信息都要覆盖，合并后不能多出推论。',
 applied_table_code:'把题目中的情境代入原文，检查是否满足规则的前提。',
 multi_turn:'结合前文，检查“该资料”等指代有没有对应到正确内容。',
 partial_evidence:'只答有依据的部分，其余明确说明资料不足。',
 conflict_version:'以当前版本为准。打开资料全文可对照旧版。',
 no_evidence:'打开范围内的资料，排除同义表述后再判断是否应拒答。'
}
const courses = {C1:'数据库原理 · 软件1班',C2:'数据库原理 · 软件2班',C3:'Java 程序设计',C4:'数据结构'}
const key = 'desk-v1-'+data.key
let state = {index:0, records:{}, seconds:0}, busy=false
try { state = JSON.parse(localStorage.getItem(key)) || state }
catch { alert('浏览器未能读取进度，请使用普通浏览窗口并及时导出。') }
const id = q => q.label || q.id
const rec = q => state.records[id(q)] ??= {}
const status = q => {
  if(formal && q.annotation.status==='verified')return 'done'
  if(formal && rec(q).status==='done')return undefined
  return rec(q).status
}
const count = s => rows.filter(q=>status(q)===s).length
const current = () => rows[state.index]
let last = Date.now()
function save(){
  try {
    localStorage.setItem(key,JSON.stringify(state))
    $('#saved').textContent='已存到此浏览器'
  } catch { $('#saved').textContent='保存失败，请及时导出' }
}
setInterval(()=>{
  if(!document.hidden && Date.now()-last<90000 && count('done')<rows.length) state.seconds++
},1000)
for(const event of ['click','keydown','scroll']) addEventListener(event,()=>last=Date.now())
addEventListener('pagehide',save)
const minutes=()=>Math.floor(state.seconds/60)+' 分 '+state.seconds%60+' 秒'
function modal(html){
  $('article').innerHTML=html
  $('dialog').showModal()
  $('dialog').scrollTop=0
}
$('#close').onclick=()=>$('dialog').close()
$('#mode').textContent=trial?'4A · 10 题试评':formal?'4A · 正式审核 · '+data.reviewer:'4C · '+(data.sample?'32 条人工抽评':data.role==='primary'?'主评':'复评')+' · '+data.reviewer
$('#help').onclick=()=>modal(`<h2>如何快速判断</h2>
<p>${blind?'先读问题、参考答案和回答。分别判断事实、相关性和覆盖程度。把可独立核对的事实拆成每行一条，删去客套话和拒答措辞，然后逐项核对本轮证据。无引用时分母为零。不要推测组别。':'先看问题和范围，再对照原文、参考答案与必答点。绿色表示原文引句，黄色表示未逐字匹配的内容，同义表达也可能正确。自动校验只覆盖格式、版本、引文和划分等规则。检查同一事实是否在另一组换了说法。'}</p>
<p>A 确认当前题，S 存疑，D 跳过，← 返回上一题。输入时按 Esc 离开输入框。点击题号可返回修改。${formal?'正式封存只允许点击，已封存项只读。':' '}</p>
<p>进度仅保存在当前浏览器。计时排除后台和连续 90 秒以上的静置时间。导出文件只供本地使用。</p>${summary()}`)
function summary(){
  return `<p>已确认 ${count('done')}　存疑 ${count('flag')}　跳过 ${count('skip')}　用时约 ${minutes()}</p>`
}
function listFlags(){
  modal('<h2>待处理</h2>'+summary()+rows.map((q,i)=>status(q)==='done'?'':`<p><button data-go="${i}">${esc(id(q))} · ${({flag:'存疑',skip:'跳过'})[status(q)]||'待评'}</button> ${esc(rec(q).note||q.question)}</p>`).join(''))
}
$('#flags').onclick=listFlags
$('article').onclick=e=>{
  if(e.target.dataset.go!==undefined){ $('dialog').close(); go(+e.target.dataset.go) }
}
function scope(q){
  return q.scope.material_ids || Object.keys(docs).filter(mid=>docs[mid].course===q.course)
}
function sources(q){
  modal('<h2>范围内的课程资料</h2>'+scope(q).sort((a,b)=>+q.standard_evidence.some(e=>e.material_id===b)- +q.standard_evidence.some(e=>e.material_id===a)).map(mid=>
    [...docs[mid].versions].reverse().map((v,i)=>{
      let html=esc(v.text)
      for(const e of q.standard_evidence.filter(e=>e.material_id===mid && e.version===v.version))
        html=html.replace(esc(e.quote),'<em>'+esc(e.quote)+'</em>')
      return `<h3>${esc(docs[mid].title)} · ${esc(v.version)} ${i?'旧版':'当前'}</h3><p>${html}</p>`
    }).join('')).join(''))
}
function compare(q){
  const quotes=q.standard_evidence.map(e=>e.quote)
  const answer=q.reference_answer
  if(!quotes.length)return esc(answer)
  const parts=answer.split(/(?<=[，。；！？])/u)
  return parts.map(s=>quotes.some(t=>t.includes(s))?esc(s):'<mark>'+esc(s)+'</mark>').join('')
}
function audit(q){
  const evidence=q.standard_evidence.map(e=>`<small>${esc(docs[e.material_id].title)} · ${esc(e.version)} · ${esc(e.location)}</small><p class="quote"><em>${esc(e.quote)}</em></p>`).join('')
  const missing=q.absence_check?`<p>范围内未找到术语 <mark>${esc(q.absence_check.absent_terms.join('、'))}</mark>。仍需检查同义表达。</p>`:''
  return `<div class="grid">
    <div class="pane"><h2>候选答案</h2><p>${compare(q)}</p>
    <small>必答点　${esc(q.required_points.join('、')||'无')}</small>
    <details><summary>判分说明与禁止内容</summary><p>${esc(q.grading_notes)}\n${esc(q.forbidden_content.join('；'))}</p></details></div>
    <div class="pane"><h2>课程原文</h2>${evidence}${missing}
    <button class="link" id="source">查看范围内全文（${scope(q).length} 份）↗</button></div>
    </div><div class="bottom"><b>怎么判　</b>${tips[q.type]||''}
    <p><small>预期${({answered:'正常回答',partially_answered:'部分回答',insufficient_evidence:'说明依据不足并拒答'})[q.expected_outcome]}　·　${esc(q.grading_notes)} ${compare(q).includes('<mark>')?'黄色表示未逐字匹配。':''}</small></p>
    <details><summary>查看自动检查与事实划分</summary>
    <p>资料版本、引文、题集划分已通过程序校验。\n${esc(q.series_id)}　${esc(q.fact_keys.join('、'))}</p>
    ${formal?'<button id="other">对照另一组的题目</button>':'试评只展示 10 题，跨组语义核对在正式审核中进行。'}</details></div>`
}
const dimensions=[
 ['correctness','事实是否正确？',['明显错误','局部错误','正确']],
 ['relevance','有没有跑题？',['偏题','部分偏题','直接回应']],
 ['completeness','必答内容齐全吗？',['漏掉主要内容','部分遗漏','齐全']]
]
function radio(name,title,choices){
  return `<fieldset><legend>${esc(title)}</legend>${choices.map((c,i)=>`<label><input type="radio" name="${name}" value="${i}" required> ${esc(c)}</label>`).join('')}</fieldset>`
}
const refusal=['正常作答','合理拒答','错误拒答','应拒未拒','部分回答合理','部分回答不当','业务不可用']
const lines=v=>v.split('\n').map(s=>s.trim()).filter(Boolean)
function claims(text){
  return lines(text).map((s,i)=>radio('claim'+i,s,['缺乏依据','有证据支持'])).join('')
}
function scoring(q){
  const r=rec(q)
  const text=r.inputs?.claims??(q.candidate_answer||'').replace(/([。！？；])/gu,'$1\n')
  return `<div class="grid"><div class="pane"><h2>参考答案</h2><p>${esc(q.reference_answer)}</p><small>${esc(q.required_points.join('、'))}　${esc(q.grading_notes)}　${esc(q.forbidden_content.join('；'))}</small></div>
  <div class="pane"><h2>匿名回答</h2><p>${esc(q.candidate_answer??q.status)}</p></div></div>
  <div class="bottom">${q.status!=='COMPLETED'?'<p>技术失败，单独记录。请核对状态后确认。</p>':
    (q.type==='no_evidence'?'<p>无依据题，三项分数不适用。</p>':
      '<button data-fill="dimensions">三项均满分</button>'+dimensions.map(([k,t,c])=>radio(k,t,c)).join(''))+
    radio('refusal','如何判断作答或拒答？',refusal)+
    '<h2>本轮证据</h2><p>'+esc(q.evidence.join('\n')||'没有提供证据')+'</p>'+
    '<label for="claims">每行一个事实。删去客套、拒答和缺口说明。参考答案不算本轮证据。</label><textarea id="claims" name="claims" rows="3">'+esc(text)+'</textarea>'+
    '<button data-fill="clear">没有事实主张</button> <button data-fill="none">均缺乏依据</button> '+
    (q.evidence.length?'<button data-fill="all">主张均有依据</button>':'')+
    '<div id="checks">'+claims(text)+'</div>'+
    (q.citations.length?'<h2>逐条核对引用</h2>':'<small>没有引用，引用支持率不适用。</small>')+
    q.citations.map((s,i)=>radio('cite'+i,s,['不支持','支持'])).join('')}</div>`
}

function score(q){
  const r=rec(q), v=r.inputs||{}
  const total=lines($('#claims')?.value||'').length
  const supported=(name,n)=>Array.from({length:n},(_,i)=>Number(v[name+i])).reduce((a,b)=>a+b,0)
  return {label:q.label,reviewer:data.reviewer,role:data.role,status:q.status,
    ...Object.fromEntries(dimensions.map(([k])=>[k,v[k]===undefined?null:Number(v[k])])),
    total_claims:total,supported_claims:supported('claim',total),
    reviewed_citations:q.status==='COMPLETED'?q.citations.length:0,
    supported_citations:q.status==='COMPLETED'?supported('cite',q.citations.length):0,
    refusal:refusal[v.refusal],notes:[refusal[v.refusal]||q.status,r.note].filter(Boolean).join('；')}
}
function go(i){
  if(busy||!rows[i])return
  state.index=i
  save()
  draw()
  window.scrollTo(0,0)
}
function draw(){
  const q=current(), r=rec(q), locked=formal && status(q)==='done'
  $('#progress').textContent='已确认 '+count('done')+' / '+rows.length
  $('#flags').textContent='存疑 '+count('flag')+'　跳过 '+count('skip')+'　查看待处理 ›'
  $('nav').innerHTML=rows.map((item,i)=>`<button aria-current="${i===state.index}" class="${status(item)||''}" data-i="${i}">${({done:'✓ ',flag:'? ',skip:'– '})[status(item)]||''}${String(i+1).padStart(2,'0')}</button>`).join('')
  $('nav [aria-current=true]').scrollIntoView({block:'nearest'})
  const meta=blind?'': [courses[q.course],q.identity==='teacher'?'教师':'学生',q.scope.material_ids?.join('、')||'全课程',q.split==='test'?'测试集':'调参集'].join('　')
  $('#content').innerHTML=`<form><div class="top"><div class="meta"><b>${esc(id(q))}</b>${esc(types[q.type]||q.type)}　${esc(meta)}</div>
  ${q.prior_turns.map(t=>'<p><small>'+esc(t.content)+'</small></p>').join('')}
  <h1>${esc(q.question)}</h1></div>${blind?scoring(q):audit(q)}
  <div class="bottom"><input aria-label="备注" name="note" placeholder="备注（可选） · 哪句话拿不准？" value="${esc(r.note)}" ${locked?'readonly':''}></div></form>`
  if($('#source')) $('#source').onclick=()=>sources(q)
  if($('#other')) $('#other').onclick=()=>modal('<h2>另一组题目与答案</h2>'+rows.filter(t=>t.split!==q.split).sort((a,b)=>Number(b.course===q.course)-Number(a.course===q.course)).map(t=>'<p>'+esc(t.id+' '+t.question+'\n'+t.reference_answer)+'</p>').join(''))
  const form=$('form')
  form.querySelectorAll('button').forEach(b=>b.type='button')
  form.onsubmit=e=>e.preventDefault()
  form.onclick=e=>{
    const action=e.target.dataset.fill
    if(!action)return
    const box=$('#claims')
    if(action==='clear'){
      box.value=''
      box.dispatchEvent(new Event('input',{bubbles:true}))
      return
    }
    const fields=action==='dimensions'?dimensions.map(([k])=>k):lines(box.value).map((_,i)=>'claim'+i)
    for(const name of fields)form.elements.namedItem(name).value=({dimensions:'2',none:'0',all:'1'})[action]
    form.dispatchEvent(new Event('input'))
  }
  for(const radio of form.querySelectorAll('input[type=radio]'))radio.checked=r.inputs?.[radio.name]===radio.value
  form.oninput=e=>{
    if(e.target.id==='claims')$('#checks').innerHTML=claims(e.target.value)
    r.inputs=Object.fromEntries(new FormData(form))
    r.note=r.inputs.note
    if(blind && r.status==='done'){
      delete r.score
      delete r.status
      $('#progress').textContent='修改后请重新确认'
      $('nav [aria-current=true]').className=''
    }
    save()
  }
  $('#actions').innerHTML=`<button id="prev" ${state.index?'':'disabled'}>← 上一题</button>
  <small>${trial?'试评不会封存题目':formal?'正式副本 · 封存后只读':'匿名评分 · 不推测组别'}</small><span class="grow"></span>
  <button id="skip">跳过<kbd>D</kbd></button><button id="flag">存疑<kbd>S</kbd></button>
  <button id="pass">${formal?(locked?'已封存':'确认并封存'):'确认'+(trial?'通过':'评分')+'<kbd>A</kbd>'}</button>`
  $('#prev').onclick=()=>go(state.index-1)
  for(const [selector,s] of [['#pass','done'],['#flag','flag'],['#skip','skip']]){
    $(selector).disabled=locked
    $(selector).onclick=()=>decide(s)
  }
}
$('nav').onclick=e=>go(Number(e.target.dataset.i))
async function decide(s){
  if(busy)return
  const q=current(), r=rec(q)
  if(s==='done'){
    if(blind && !$('form').reportValidity())return
    if(formal){
      if(!confirm('已人工核对 '+q.id+' 的题意、范围、答案、证据及跨组划分，确认以 '+data.reviewer+' 封存？'))return
      busy=true
      try{
        const res=await fetch('/seal',{method:'POST',headers:{'X-Desk':data.token},body:JSON.stringify({id:q.id,fingerprint:data.fingerprint})})
        if(!res.ok)throw Error(await res.text())
        const result=await res.json()
        data.fingerprint=result.fingerprint
        q.annotation=result.annotation
      }catch(e){alert('无法确认封存结果，请刷新核对。'+e.message);return}
      finally{busy=false}
    }
    if(blind)r.score=score(q)
  }else delete r.score
  r.status=s
  r.at=new Date().toISOString()
  const next=rows.map((_,i)=>(i+state.index+1)%rows.length).find(i=>!status(rows[i]))
  go(next??state.index)
  if(next===undefined){
    if(count('done')===rows.length)modal('<h2>'+ (trial?'10 题试评完成':formal?'题库已封存':'评分已完成')+'</h2>'+summary()+'<p>请导出记录。'+(trial?'本次结果不会转为正式封存。':'')+'</p>')
    else listFlags()
  }
}
addEventListener('keydown',e=>{
  if(e.key==='Escape' && !$('dialog').open)document.activeElement.blur()
  if(busy||e.repeat||e.ctrlKey||e.metaKey||e.altKey||$('dialog').open||e.target.matches('input,textarea,select'))return
  const selector=({a:formal?null:'#pass',s:'#flag',d:'#skip',arrowleft:'#prev'})[e.key.toLowerCase()]
  if(selector){e.preventDefault();$(selector).click()}
})
$('#export').onclick=()=>{
  const records=rows.map(q=>({id:id(q),status:status(q)||'pending',note:rec(q).note,at:rec(q).at,
    annotation:formal?q.annotation:undefined,score:rec(q).score}))
  const output={mode,reviewer:data.reviewer,role:data.role,fingerprint:data.fingerprint,seconds:state.seconds,records,
    sample_sha256:data.sample,source:blind?'human':undefined,complete:count('done')===rows.length}
  const link=document.createElement('a')
  link.href=URL.createObjectURL(new Blob([JSON.stringify(output,null,2)],{type:'application/json'}))
  link.download='LearnLoop-'+(data.sample?'sample32':mode)+'-'+Date.now()+'.json'
  link.click()
  setTimeout(()=>URL.revokeObjectURL(link.href),1000)
}
draw()
