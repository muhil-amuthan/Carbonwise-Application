import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
const script=readFileSync(new URL('../live-workspace.js',import.meta.url),'utf8');
function launch(storage=new Map()){
 let calls=0,toasts=0;
 const element={hidden:true};
 const context={window:{switchView(){},enterApp(){},openProfileModal(){},loginAsDemo(){calls++;}},document:{getElementById(id){return id==='demo-access'?element:null;},addEventListener(){}},localStorage:{getItem:k=>storage.get(k),setItem:(k,v)=>storage.set(k,v)},showToast(){toasts++;},currentUser:null};
 vm.createContext(context);
 vm.runInContext(script,context);
 return {context,element,calls:()=>calls,toasts:()=>toasts,storage};
}
test('show demo to a fresh visitor, consume once, hide on future visits',()=>{
 const a=launch();assert.equal(a.element.hidden,false);
 a.context.window.loginAsDemo('CONSUMER');
 assert.equal(a.calls(),1);assert.equal(a.element.hidden,true);
 a.context.window.loginAsDemo('INDUSTRIAL');
 assert.equal(a.calls(),1);assert.equal(a.toasts(),1);
 const b=launch(a.storage);assert.equal(b.element.hidden,true);
 b.context.window.loginAsDemo('INDUSTRIAL');assert.equal(b.calls(),0);
});
test('successful account creation consumes demo eligibility',()=>{
 const a=launch();a.context.window.markCarbonWiseDemoConsumed();assert.equal(a.element.hidden,true);
 assert.equal(launch(a.storage).element.hidden,true);
});
