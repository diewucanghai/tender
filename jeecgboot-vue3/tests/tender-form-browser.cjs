// Isolated browser component tests; directory fixtures replace HTTP and Jeecg's platform modals.
// Uses the real business/expert form SFCs and Ant Design Vue controls. Does not log into any account.
const fs = require('node:fs'),
  path = require('node:path'),
  os = require('node:os'),
  http = require('node:http'),
  { spawn } = require('node:child_process');
const { build } = require('esbuild'),
  { parse, compileScript } = require('vue/compiler-sfc');
const root = path.resolve(__dirname, '..');
async function main() {
  const bundle = await build({
    absWorkingDir: root,
    stdin: {
      contents: `import {mount} from '@vue/test-utils';import {reactive,nextTick} from 'vue';import Ant,{Select,Input,InputNumber,Switch} from 'ant-design-vue';import Business from './src/views/tender/business/CommandForm.vue';import Expert from './src/views/tender/expert/CommandForm.vue';
const done=[];const check=(ok,label)=>{if(!ok)throw Error(label);done.push(label)};const wait=()=>new Promise(r=>setTimeout(r,30));function form(C,data,path,project={}){document.querySelector('#case').innerHTML='';const model=reactive(data);const w=mount(C,{attachTo:'#case',props:{model,path,project,detail:project},global:{plugins:[Ant]}});return {model,w}};function item(w,label){const found=w.findAll('.ant-form-item').find(x=>x.find('label').exists()&&x.find('label').text()===label);if(!found)throw Error('missing: '+label);return found};
(async()=>{let {model,w}=form(Business,{ownerId:'a',contractId:'old',external:[]},'/projects/test/save',{node:1});await wait();const team=item(w,'配合人（可多选）').getComponent({name:'FixtureUser'});team.vm.$emit('update:value',['u1','u2']);await nextTick();check(model.helpers.join(',')==='u1,u2','配合人多选写入用户ID');item(w,'承办部门（内部组织，选填）').getComponent({name:'FixtureDepartment'}).vm.$emit('update:value',['d1']);await nextTick();check(model.departmentId==='d1','组织单选保存组织ID');item(w,'招标人档案').getComponent(Select).vm.$emit('change','b');await wait();check(model.contractId===undefined,'变更业主清空旧合同');check(item(w,'该招标人合同').getComponent(Select).props('options').every(x=>x.value==='b-contract'),'合同选项随业主变化');w.unmount();({model,w}=form(Business,{bids:[]},'/projects/test/save',{node:3}));await w.get('textarea').setValue('外部甲\\t1000\\n外部乙\\t2000');await w.findAll('button').find(x=>x.text()==='导入行').trigger('click');check(model.bids.length===2&&model.bids[1].price===2000,'粘贴两家外部供应商及最终报价');await w.get('textarea').setValue('错行\\t-3');await w.findAll('button').find(x=>x.text()==='导入行').trigger('click');check(model.bids.length===2,'错误粘贴不部分覆盖');w.unmount();({model,w}=form(Business,{participants:['外部乙'],rank:[]},'/projects/test/save',{node:5,n3:{bids:[{bid:false,name:'弃标甲'},{bid:true,name:'外部乙',price:2000}]}}));check(item(w,'参评供应商').getComponent(Select).props('options').length===1,'非投标人不进入评审选项');item(w,'中标人').getComponent(Select).vm.$emit('change','外部乙');await nextTick();check(model.price===2000,'选中中标方带入最终报价');item(w,'参评供应商').getComponent(Select).vm.$emit('change',[]);await nextTick();check(!model.winner&&model.price===undefined,'剔除后清空中标人和价格');w.unmount();({model,w}=form(Expert,{groups:[],project:'HX',owner:'外部业主',purchase:1},'/tasks/id/edit',{linkedProject:'biz'}));check(item(w,'招标人').getComponent(Input).props('disabled')===true,'已绑定申请的招标人不可改写');w.unmount();({model,w}=form(Expert,{},'/tasks/id/draw'));await wait();check(item(w,'适用规则').getComponent(Select).props('options')[0].value==='rule-1','抽取规则取目录而非手填ID');w.unmount();document.querySelector('#result').textContent=JSON.stringify({passed:done})})().catch(e=>document.querySelector('#result').textContent=JSON.stringify({failed:String(e),done}));`,
      resolveDir: root,
      loader: 'js',
    },
    bundle: true,
    write: false,
    platform: 'browser',
    format: 'iife',
    define: {
      'process.env.NODE_ENV': '"production"',
      __VUE_OPTIONS_API__: 'true',
      __VUE_PROD_DEVTOOLS__: 'false',
      __VUE_PROD_HYDRATION_MISMATCH_DETAILS__: 'false',
    },
    plugins: [
      {
        name: 'fixture',
        setup(b) {
          b.onResolve({ filter: /^\/@\// }, (a) => ({ path: a.path, namespace: 'fixtures' }));
          b.onLoad({ filter: /.*/, namespace: 'fixtures' }, (a) => ({
            loader: 'js',
            resolveDir: root,
            contents: a.path.includes('axios')
              ? `export const defHttp={get:async({url,params})=>url.endsWith('/rule')?[{id:'rule-1',name:'测试规则',revision:1}]:url.endsWith('/contract')?[{id:params.owner+'-contract',code:'对应合同'}]:url.endsWith('/owner')?[{id:'a',name:'业主甲'},{id:'b',name:'业主乙'}]:[{id:'cat1',name:'工程',library:'测试库'}]}`
              : `import {h} from 'vue';export default {name:'${a.path.includes('JSelectDept.vue') ? 'FixtureDepartment' : 'FixtureUser'}',props:['value'],emits:['update:value'],render(){return h('button','目录选择')}}`,
          }));
          b.onLoad({ filter: /CommandForm\.vue$/ }, (a) => {
            const d = parse(fs.readFileSync(a.path, 'utf8')).descriptor;
            return { contents: compileScript(d, { id: 'fixture', inlineTemplate: true }).content, loader: 'ts', resolveDir: path.dirname(a.path) };
          });
        },
      },
    ],
  });
  const server = http.createServer((r, s) => {
    if (r.url === '/bundle.js') {
      s.setHeader('Content-Type', 'text/javascript');
      s.end(bundle.outputFiles[0].contents);
    } else {
      s.setHeader('Content-Type', 'text/html;charset=utf-8');
      s.end(
        '<div id="case"></div><pre id="result">pending</pre><script>window.onerror=(m)=>document.querySelector("#result").textContent=JSON.stringify({failed:String(m)});</script><script src="/bundle.js"></script>'
      );
    }
  });
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'tender-ui-test-'));
  try {
    const browser = process.env.CHROME_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
    const page = 'http://127.0.0.1:' + server.address().port;
    const chrome = spawn(
      browser,
      [
        '--headless=new',
        '--disable-gpu',
        '--disable-background-networking',
        '--disable-extensions',
        '--no-first-run',
        '--remote-debugging-port=0',
        '--user-data-dir=' + dir,
        page,
      ],
      { stdio: ['ignore', 'ignore', 'pipe'] }
    );
    let err = '';
    chrome.stderr.on('data', (b) => (err += b));
    const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
    let ws;
    try {
      let target;
      for (let i = 0; i < 120 && !target; i++) {
        if (chrome.exitCode) throw Error('Browser exit ' + chrome.exitCode + ' ' + err);
        await sleep(150);
        try {
          const port = fs.readFileSync(path.join(dir, 'DevToolsActivePort'), 'utf8').split(/s/)[0];
          const pages = await (await fetch('http://127.0.0.1:' + port + '/json/list')).json();
          target = pages.find((p) => p.type === 'page' && p.url.startsWith(page));
        } catch {}
      }
      if (!target) throw Error('Browser did not open fixture: ' + err);
      ws = new WebSocket(target.webSocketDebuggerUrl);
      await new Promise((r, j) => {
        ws.onopen = r;
        ws.onerror = j;
      });
      let id = 0;
      const evalResult = () =>
        new Promise((r, j) => {
          const n = ++id;
          ws.onmessage = (e) => {
            const v = JSON.parse(e.data);
            if (v.id === n) r(v.result?.result?.value);
          };
          ws.send(
            JSON.stringify({
              id: n,
              method: 'Runtime.evaluate',
              params: { expression: 'document.querySelector("#result")?.textContent', returnByValue: true },
            })
          );
        });
      let raw;
      for (let i = 0; i < 120; i++) {
        raw = await evalResult();
        if (raw && raw !== 'pending') break;
        await sleep(120);
      }
      if (!raw || raw === 'pending') throw Error('Test page did not complete: ' + err);
      console.log(raw);
      if (!JSON.parse(raw).passed) process.exitCode = 1;
    } finally {
      if (ws) {
        ws.send(JSON.stringify({ id: 999, method: 'Browser.close' }));
        ws.close();
      } else chrome.kill();
    }
  } finally {
    server.close();
    try {
      fs.rmSync(dir, { recursive: true, force: true, maxRetries: 2 });
    } catch {}
  }
}
main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
