import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
const source=readFileSync(new URL('../app.js',import.meta.url),'utf8');
function harness(role) {
  const elements=new Map();
  const classes=()=>({add(){},remove(){},toggle(){}});
  const get=id=>{if(!elements.has(id))elements.set(id,{value:'',classList:classes(),innerHTML:'',disabled:false,querySelector(){return {textContent:''}},style:{},appendChild(){}});return elements.get(id);};
  const values={'reg-role':role,'reg-name':'Test Account','reg-email':'qa@example.invalid','reg-password':'ExampleStrongPassword123','reg-city':'Chennai','reg-phone':'1234','reg-address':'Example Home','reg-household-size':'3','reg-meter':'test-meter','reg-company':'Example Company','reg-sector':'Textile','reg-facility':'Example Site'};
  for(const [k,v] of Object.entries(values))get(k).value=v;
  let sent;
  const context=vm.createContext({window:{},document:{getElementById:get,addEventListener(){},createElement(){return get('toast')}},fetch:async(url,opts)=>{sent=JSON.parse(opts.body);return {ok:true,json:async()=>({userId:'account',token:'test',role})}},setTimeout(){},localStorage:{setItem(){},removeItem(){}},console});
  vm.runInContext(source,context);
  return {context,get,sent:()=>sent};
}
for(const role of ['USER','CONSUMER','INDUSTRIAL'])test('registration submits only selected role data for '+role,async()=>{
  const h=harness(role);
  await vm.runInContext('register()',h.context);
  const p=h.sent();
  assert.equal(p.role,role);
  assert.equal(p.city,'Chennai');
  assert.equal('companyName' in p,role==='INDUSTRIAL');
  assert.equal('address' in p,role==='CONSUMER');
  if(role==='CONSUMER')assert.equal(p.householdSize,3);
});
test('registration rejects missing industry details before sending',async()=>{
  const h=harness('INDUSTRIAL');h.get('reg-company').value='';
  await vm.runInContext('register()',h.context);
  assert.equal(h.sent(),undefined);
});

test('Google sign-in reports popup blockers and unauthorized domains explicitly',()=>{
  const h=harness('USER');
  assert.match(vm.runInContext('googleErrorMessage("auth/popup-blocked")',h.context),/blocked.*popup/i);
  assert.match(vm.runInContext('googleErrorMessage("auth/unauthorized-domain")',h.context),/not configured/i);
});
test('preinitialized Google sign-in starts its popup synchronously on click',async()=>{
  const h=harness('USER');
  vm.runInContext(`let popupStarted=false;
    firebaseReady={authentication:{},auth:{GoogleAuthProvider:class {setCustomParameters(){}},signInWithPopup(){popupStarted=true;return Promise.reject({code:'auth/popup-blocked'});}}};`,h.context);
  const operation=vm.runInContext('googleSignIn()',h.context);
  assert.equal(vm.runInContext('popupStarted',h.context),true);
  await operation;
  assert.equal(h.get('google-signin').disabled,false);
});
