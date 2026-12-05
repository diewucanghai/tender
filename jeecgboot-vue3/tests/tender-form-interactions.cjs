// Offline Vue renderer test: compiles the actual SFCs and dispatches their handlers.
// Platform directory pickers, HTTP and visual Ant controls are boundary doubles. Not browser UAT.
const fs = require('node:fs'),
  path = require('node:path'),
  Module = require('node:module'),
  assert = require('node:assert/strict');
const { compileScript, parse } = require('vue/compiler-sfc'),
  ts = require('typescript'),
  Vue = require('vue');
const { createRenderer, defineComponent, h, reactive, nextTick } = Vue;
const renderer = createRenderer({
  createElement: (type) => ({ type, children: [], props: {} }),
  createText: (text) => ({ text }),
  createComment: (text) => ({ text }),
  setText: (el, text) => (el.text = text),
  setElementText: (el, text) => (el.text = text),
  parentNode: (el) => el.parent,
  nextSibling: (el) => el.parent?.children[el.parent.children.indexOf(el) + 1],
  patchProp: (el, k, old, v) => (el.props[k] = v),
  insert(el, parent, anchor) {
    if (el.parent) {
      const a = el.parent.children;
      a.splice(a.indexOf(el), 1);
    }
    el.parent = parent;
    const i = anchor ? parent.children.indexOf(anchor) : -1;
    if (i < 0) parent.children.push(el);
    else parent.children.splice(i, 0, el);
  },
  remove(el) {
    const a = el.parent?.children;
    if (a) a.splice(a.indexOf(el), 1);
  },
});
const notices = [];
function control(type) {
  return defineComponent({ name: type, inheritAttrs: false, setup: (_, c) => () => h(type, c.attrs, c.slots.default?.()) });
}
function compile(file) {
  const f = path.resolve(__dirname, '../src/views/tender', file),
    d = parse(fs.readFileSync(f, 'utf8')).descriptor;
  const code = compileScript(d, { id: file, inlineTemplate: true }).content;
  const m = new Module(f, module);
  m.paths = module.paths;
  m.require = function (key) {
    if (key.includes('JSelectUser')) return control('people');
    if (key.includes('JSelectDept')) return control('department');
    if (key.includes('/utils/http/axios'))
      return {
        defHttp: {
          get: async ({ url, params }) =>
            url.endsWith('/contract')
              ? [{ id: params.owner + '-contract', code: '定向合同' }]
              : url.endsWith('/owner')
                ? [
                    { id: 'A', name: '业主甲' },
                    { id: 'B', name: '业主乙' },
                  ]
                : url.endsWith('/rule')
                  ? [{ id: 'rule', name: '规则', revision: 1 }]
                  : [{ id: 'cat', name: '工程', library: '测试库' }],
        },
      };
    if (key === 'ant-design-vue') return { message: { warning: (m) => notices.push(m) } };
    return require(key);
  };
  m._compile(
    ts.transpileModule(code, { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022, esModuleInterop: true } })
      .outputText,
    f
  );
  return m.exports.default;
}
const sleep = () => new Promise((r) => setImmediate(r));
async function mount(component, data, props) {
  const model = reactive(data),
    root = { children: [] },
    app = renderer.createApp({ render: () => h(component, { model, ...props }) });
  for (const name of [
    'a-form',
    'a-form-item',
    'a-select',
    'a-input',
    'a-input-number',
    'a-textarea',
    'a-switch',
    'a-button',
    'a-card',
    'a-divider',
    'a-alert',
    'a-checkbox-group',
  ])
    app.component(name, control(name));
  app.mount(root);
  await sleep();
  await nextTick();
  function walk(n) {
    return [n, ...(n.children || []).flatMap(walk)];
  }
  return {
    model,
    app,
    all: () => walk(root),
    field(label) {
      const i = walk(root).find((x) => x.type === 'a-form-item' && x.props.label === label);
      assert.ok(i, label);
      return walk(i).find((x) => ['department', 'people', 'a-select', 'a-input', 'a-switch', 'a-input-number'].includes(x.type));
    },
  };
}
(async () => {
  const business = compile('business/CommandForm.vue'),
    expert = compile('expert/CommandForm.vue');
  let x = await mount(business, { ownerId: 'A', contractId: 'old', external: [] }, { path: '/projects/id/save', project: { node: 1 } });
  x.field('配合人（可多选）').props['onUpdate:value'](['a', 'b']);
  assert.deepEqual([...x.model.helpers], ['a', 'b']);
  x.field('承办部门（内部组织，选填）').props['onUpdate:value'](['d']);
  assert.equal(x.model.departmentId, 'd');
  await x.field('招标人档案').props.onChange('B');
  await nextTick();
  assert.equal(x.model.contractId, undefined);
  assert.deepEqual(
    x.field('该招标人合同').props.options.map((v) => v.value),
    ['B-contract']
  );
  x.app.unmount();
  console.log('PASS 内部人员多选、组织单选、换业主清合同并重新过滤');
  x = await mount(business, { bids: [] }, { path: '/projects/id/save', project: { node: 3 } });
  const paste = x.all().find((i) => i.type === 'a-textarea');
  const importRows = x.all().find((i) => i.type === 'a-button' && i.children.some((c) => c.text === '导入行'));
  paste.props['onUpdate:value']('外部甲\t1000\n外部乙\t2000');
  importRows.props.onClick();
  assert.equal(x.model.bids.length, 2);
  assert.equal(x.model.bids[1].price, 2000);
  paste.props['onUpdate:value']('坏行\t-1');
  importRows.props.onClick();
  assert.equal(x.model.bids.length, 2);
  assert.ok(notices.length);
  x.app.unmount();
  console.log('PASS 供应商粘贴与错误报价整批拒绝');
  x = await mount(
    business,
    { participants: ['乙'], rank: ['乙'] },
    {
      path: '/projects/id/save',
      project: {
        node: 5,
        n3: {
          bids: [
            { bid: true, name: '乙', price: 300 },
            { bid: false, name: '甲' },
          ],
        },
      },
    }
  );
  assert.deepEqual(
    x.field('参评供应商').props.options.map((v) => v.value),
    ['乙']
  );
  await x.field('中标人').props.onChange('乙');
  assert.equal(x.model.price, 300);
  await x.field('参评供应商').props.onChange([]);
  assert.equal(x.model.winner, undefined);
  assert.equal(x.model.price, undefined);
  assert.equal(x.model.rank.length, 0);
  x.app.unmount();
  console.log('PASS 非投标者排除、中标价默认带入、剔除联动清理');
  x = await mount(expert, { groups: [] }, { path: '/tasks/id/edit', detail: { linkedProject: 'p' } });
  assert.ok(x.field('招标人').props.disabled);
  assert.ok(x.field('项目编号').props.disabled);
  x.app.unmount();
  x = await mount(expert, {}, { path: '/tasks/id/draw', detail: {} });
  assert.equal(x.field('适用规则').props.options[0].value, 'rule');
  x.app.unmount();
  console.log('PASS 项目绑定字段只读、规则从目录选择');
})().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
