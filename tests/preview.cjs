const assert=require('node:assert/strict'), fs=require('fs');
const element=()=>({children:[],style:{},append(b){this.children.push(b)},replaceChildren(){this.children=[]},setAttribute(){},selectionStart:0,selectionEnd:0,value:'',setRangeText(k,a,z){this.value=this.value.slice(0,a)+k+this.value.slice(z);this.selectionStart=this.selectionEnd=a+k.length},focus(){}})
const elements={}, document={createElement:element,querySelector:s=>elements[s]??=element()}
eval(fs.readFileSync('KeyGuard.html','utf8').split('<script>')[1].split('</script>')[0])
function tap(key,long=false){const b=elements.section.children.flatMap(row=>row.children).find(k=>k.textContent===key);assert(b,key);if(long){b.onpointerdown({preventDefault(){}});const now=Date.now;Date.now=()=>now()+500;b.onclick();Date.now=now}else b.onclick()}
for(const k of ['Ñ','a','⌫','!#1','1/2','¿','ABC','a','☺','😀','⌫','←'])tap(k)
tap('e',true);assert.equal(elements.textarea.value,'Ñ¿aé');console.log('OK')
const layout=JSON.parse(fs.readFileSync('app/src/main/assets/layout.json','utf8'))
function keys(){return elements.section.children.slice(1).map(row=>row.children.map(b=>b.textContent))}
tap('!#1')
const first=[...'1234567890']
assert.deepEqual(keys(),[first,[...'+×÷=/_<>[]'],[...'!@#$%^&*()'],['1/2','-',"'","\u0022",':',';',',','?','⌫'],['ABC',...layout.bottom.slice(1)]])
const secondRows=['1234567890','\x60~\\|{}€£¥₩','°•○●□■♤♡◇♧','☆▪¤《》¡¿']
assert.deepEqual(layout.symbols2,secondRows)
for(const page of ['symbols','symbols2']){
 if(page==='symbols2'){
  assert.deepEqual(keys(),[first,[...secondRows[1]],[...secondRows[2]],
   ['2/2',...secondRows[3],'⌫'],['ABC',...layout.bottom.slice(1)]])
 }
 const chars=layout[page].join('')
 const before=elements.textarea.value
 for(const k of chars)tap(k)
 assert.equal(elements.textarea.value,before+chars)
 tap('⌫')
 assert.equal(elements.textarea.value,before+chars.slice(0,-1))
 tap(page==='symbols'?'1/2':'2/2')
}
assert.equal(keys()[3][0],'1/2')
tap('1/2');tap('ABC');tap('ñ');tap('!#1')
assert.equal(keys()[3][0],'1/2')
console.log('Ambas páginas, borrado y regreso a letras correctos')
function toolbar(){return elements.section.children[0].children.map(b=>b.textContent)}
assert.deepEqual(toolbar(),['☺','▤','⚙','•••'])
assert.deepEqual(toolbar(),layout.toolbar)
const beforeSettings=elements.textarea.value
tap('⚙')
assert.equal(elements.textarea.value,beforeSettings)
assert.match(elements.p.textContent,/Android/)
for (const key of ['1/2','ABC']){
 tap(key)
 tap('☺')
 assert.deepEqual(toolbar(),layout.emoji)
 tap('←')
 tap('•••')
 assert.deepEqual(toolbar(),layout.shortcuts)
 tap('ü')
 assert.ok(elements.textarea.value.endsWith('ü'))
 tap('←')
 assert.deepEqual(toolbar(),layout.toolbar)
}
console.log('Barra y menús correctos')
