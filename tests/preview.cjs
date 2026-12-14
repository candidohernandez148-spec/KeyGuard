const assert=require('node:assert/strict'), fs=require('fs');
const element=()=>({children:[],style:{},append(b){this.children.push(b)},replaceChildren(){this.children=[]},setAttribute(){},selectionStart:0,selectionEnd:0,value:'',setRangeText(k,a,z){this.value=this.value.slice(0,a)+k+this.value.slice(z);this.selectionStart=this.selectionEnd=a+k.length},focus(){}})
const elements={}, document={createElement:element,querySelector:s=>elements[s]??=element()}
eval(fs.readFileSync('KeyGuard.html','utf8').split('<script>')[1].split('</script>')[0])
function flatten(el){return [el,...el.children.flatMap(flatten)]}
function tap(key,long=false){const b=flatten(elements.section).find(k=>k.textContent===key&&k.onclick);assert(b,key);if(long){b.onpointerdown({preventDefault(){}});const now=Date.now;Date.now=()=>now()+500;b.onclick();Date.now=now}else b.onclick()}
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
assert.deepEqual(toolbar(),['☺','▤','⚙'])
assert.deepEqual(toolbar(),layout.toolbar)
const beforeSettings=elements.textarea.value
tap('⚙')
assert.equal(elements.textarea.value,beforeSettings)
assert.equal(elements.section.children.length,7)
tap('Tema')
assert.match(elements.section.className,/light/)
tap('Tema');tap('Tema')
tap('Una mano')
assert.match(elements.section.className,/left/)
tap('Una mano')
assert.match(elements.section.className,/right/)
tap('Una mano')
tap('Escritura');tap('Fila de números')
tap('←')
assert.deepEqual(keys()[0],first)
for (const key of ['1/2','ABC']){
 tap(key)
 tap('☺')
 assert.deepEqual(toolbar(),['←','Emojis','★','⌕','⌫'])
 tap('←')
 tap('⚙');tap('Herramientas')
 assert.deepEqual(toolbar(),layout.shortcuts)
 tap('ü')
 assert.ok(elements.textarea.value.endsWith('ü'))
 tap('←')
 assert.deepEqual(toolbar(),layout.toolbar)
}
console.log('Barra y menús correctos')

assert.equal(keys().length,4)
tap('⚙');tap('Escritura');tap('Fila de números');tap('←')
assert.deepEqual(keys()[0],first)
const space=layout.bottom[3]
tap('a');tap(space);tap(space);tap('B')
assert.ok(elements.textarea.value.endsWith('a. B'))
tap('⇧');tap('⇧');tap('C');tap('D');tap('⇧');tap('e')
assert.ok(elements.textarea.value.endsWith('BCDe'))
tap('⚙');tap('Escritura');tap('Doble espacio para punto');tap('Mayúscula inicial');tap('←')
tap(space);tap(space);tap('b');tap('.');tap(space);tap('c')
assert.ok(elements.textarea.value.endsWith('e  b. c'))
console.log('Ajustes, mayúsculas y doble espacio correctos')
const box=elements.textarea
function enter(text){box.value=text;box.selectionStart=box.selectionEnd=text.length}
for(const sample of ['😀','❤️','🇲🇽','👍🏽','👩‍💻','a\u0301','👨‍👩‍👧‍👦']){
 enter('ñ'+sample);tap('⌫');assert.equal(box.value,'ñ')
}
enter('uno dos');box.selectionStart=4;tap('⌫');assert.equal(box.value,'uno ')
function extra(key){
 const b=elements.aside.children.find(x=>x.textContent===key)
 assert.ok(b,key);b.onclick()
}
enter('a🇲🇽b');tap('⚙');tap('Herramientas');extra('◀');extra('◀');assert.equal(box.selectionStart,1)
extra('▶');assert.equal(box.selectionStart,5);extra('Todo');tap('←');tap('⌫');assert.equal(box.value,'')
tap('h');tap('o');extra('hola');assert.equal(box.value,'hola ')
enter('');tap('b');tap('d');tap('s');extra('Buenos días');assert.equal(box.value,'Buenos días ')
tap('⚙');tap('Sugerencias');tap('Corregir al dar espacio');tap('←')
enter('grasias');tap(space);assert.equal(box.value,'gracias ');tap('⌫');assert.equal(box.value,'grasias')
enter('año');tap(space);assert.equal(box.value,'año ')
tap('☺');tap('⚑');tap('🇲🇽');tap('←');tap('⌫');assert.equal(box.value,'año ')
console.log('Grafemas, selección, cursor, sugerencias, corrección reversible y emojis correctos')
tap('☺')
const grid=()=>elements.section.children[2].children
assert.equal(grid().length,layout.categories.Caras.split(' ').length)
assert.equal(grid().slice(0,8).map(k=>k.textContent).join(' '),'😀 😃 😄 😁 😆 😅 🤣 😂')
assert.equal(grid().slice(40,48).map(k=>k.textContent).join(' '),'😶 🫥 😶‍🌫️ 😏 😒 🙄 😬 😮‍💨')
tap('⌕');tap('México');tap('🇲🇽');tap('◷')
assert.equal(grid()[0].textContent,'🇲🇽')
tap('←')
const originalNow=Date.now
let clock=100000
Date.now=()=>clock
enter('uno');tap('▤');tap('＋');tap('＋')
function tiles(){return grid().flatMap(c=>c.children).map(c=>c.textContent)}
assert.deepEqual(tiles(),['uno'])
tap('📌');tap('uno')
assert.deepEqual(tiles(),['uno'])
for(let i=0;i<14;i++){enter('tarjeta '+i);tap('＋')}
assert.equal(tiles().length,12)
assert.equal(grid().length,3)
tap('Mostrar menos');assert.equal(tiles().length,3)
tap('Mostrar más');tap('🗑');tap('tarjeta 13')
assert.equal(tiles().length,11)
clock+=60001
tap('Mostrar menos');assert.deepEqual(tiles(),['uno'])
enter('');tap('uno');assert.equal(box.value,'uno')
clock+=540000;tap('▤');assert.equal(tiles().length,0)
tap('←');Date.now=originalNow
console.log('Emojis, temas, recientes, fijación, tres columnas, límites y caducidad correctos')
assert.deepEqual(layout.sections.flatMap(group=>group.slice(1)).sort(),layout.options.map(option=>option[0]).sort())
for(const k of [...layout.toolbar,...layout.icons,'⇧','⇪','⌫','◎','↵','←','★','⌕','📌','🗑']){
 const path=layout.glyphs[k]
 assert.ok(path,k)
 const points=path.split(' ')
 while(points.length){
  const op=points.shift(),size={M:2,L:2,Q:4,C:6,Z:0}[op]
  assert.ok(Number.isInteger(size),op)
  for(let n=0;n<size;n++)assert.ok(Number.isFinite(Number(points.shift())),k)
 }
}
enter('');tap('h');tap('o')
assert.ok(elements.aside.children.length>=2&&elements.aside.children.length<=4)
extra('←')
assert.equal(elements.aside.children.length,0)
assert.deepEqual(toolbar(),layout.toolbar)
tap('l');extra('hola');assert.equal(box.value,'hola ')
tap('⚙');tap('Escritura');tap('Fila de números');tap('←')
assert.equal(elements.section.children.at(-2).className,'shift')
assert.equal(elements.section.children.at(-1).className,'bottom')
console.log('Iconos, grupos de ajustes, barra contextual y filas estables correctos')

// The correction toggle was enabled above. Editing an existing paragraph must
// not reinterpret the prefix of a longer word.
enter('grasiasXYZ');box.selectionStart=box.selectionEnd=7
tap(space);assert.equal(box.value,'grasias XYZ')
enter('uno dos');tap(space)
box.selectionStart=box.selectionEnd=4;tap(space)
assert.equal(box.value,'uno  dos ')
enter('');tap('h');tap('o')
const oldChoice=elements.aside.children.find(b=>b.textContent==='hola')
assert.ok(oldChoice)
enter('ho ho');oldChoice.onclick()
assert.equal(box.value,'ho ho')
for(const suffix of [' mundo',', mundo','!','\n']){
 enter(suffix);box.selectionStart=box.selectionEnd=0
 tap('h');tap('o');extra('hola')
 assert.equal(box.value,'hola'+suffix)
}
enter('grasias');tap(space);assert.equal(box.value,'gracias ')
enter('gracias otra');box.selectionStart=box.selectionEnd=8
tap('⌫');assert.equal(box.value,'graciasotra')
enter('');tap('⇧');tap('⇧');tap('H');tap('O');extra('hola')
assert.equal(box.value,'HOLA ')
console.log('Cursor, sugerencias caducadas, puntuación y mayúsculas sostenidas correctos')
function switchField(value){elements.select.value=value;elements.select.onchange()}
switchField('@');enter('')
assert.equal(keys().at(-1)[2],'@')
tap('a');tap('@');tap('b');tap('.',true)
assert.equal(box.value,'a@b.com')
assert.equal(elements.aside.children.length,0)
switchField('/');assert.equal(keys().at(-1)[2],'/')
tap('/');assert.equal(box.value,'a@b.com/')
switchField('');assert.equal(keys().at(-1)[2],',')
tap('⚙');tap('Gestos');tap('Caracteres alternativos');tap('←')
enter('');tap('S',true);assert.equal(box.value,'@')
tap('⚙');tap('Gestos');tap('Pulsación larga');tap('Pulsación larga');tap('←')
tap('S',true);assert.equal(box.value,'@S')
console.log('Correo, URL, .com, pulsación larga y símbolos alternativos correctos')
