import { reactive, watch } from 'vue';
export type Row = Record<string, any>;
export const methods = ['招标', '询比', '谈判', '竞价', '直接采购'];
export const nodes = ['项目建立', '采购文件与公告', '供应商与报价', '专家抽取申请', '评标与评审结果', '结果公示与通知', '归档'];
export const actors = ['项目经理甲', '项目经理乙', '业务负责人', '档案接收员'];
export const uid = () => crypto.randomUUID();
export const stamp = () => new Date().toLocaleString('zh-CN', { hour12: false });
export const day = (offset = 0) => {
  const d = new Date();
  d.setDate(d.getDate() + offset);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
export const clone = <T>(x: T): T => JSON.parse(JSON.stringify(x));
export const opts = (v: string[]) => v.map((value) => ({ value, label: value }));
export const cols = (v: string[][]) => v.map(([dataIndex, title]) => ({ dataIndex, key: dataIndex, title }));
export const slots = [
  [],
  ['委托函', '代理合同'],
  ['采购文件定稿', '公告凭证', '澄清答疑'],
  ['开标一览表', '签到表', '响应文件'],
  ['抽取记录'],
  ['评审报告'],
  ['公示凭证', '通知书回执', '异议材料'],
];
const defaults = ['采购文件定稿', '公告凭证', '开标一览表', '签到表', '抽取记录', '评审报告'];
function template(method: string): Row {
  return {
    method,
    version: 1,
    type: method === '谈判' || method === '直接采购' ? '邀请函' : method + '公告',
    days: 5,
    publicDays: 3,
    limit: 3,
    required: [...defaults],
    history: [],
  };
}
function blank(number: string, t: Row): Row {
  return {
    id: uid(),
    number,
    round: 1,
    created: day(),
    name: '未命名项目',
    ownerId: '',
    ownerName: '',
    manager: actors[0],
    helpers: [],
    method: t.method,
    contractId: '',
    external: [],
    budget: 0,
    charge: null,
    due: '',
    area: '天津',
    specialty: '工程',
    node: 1,
    done: [],
    config: clone(t),
    files: [],
    events: [],
    proc: { status: '草稿', version: 0, type: t.type, days: t.days, media: '公司渠道', history: [] },
    opening: { host: actors[0] },
    bids: [],
    expertId: '',
    review: { participants: [], rank: [], method: '综合评估法' },
    publication: { days: t.publicDays, objection: false },
    archive: { status: '未归档' },
  };
}
export function material(p: Row, node: number, name: string, text?: string) {
  const versions = p.files.filter((f: Row) => f.name === name);
  p.files.push({
    id: uid(),
    node,
    name,
    version: versions.length + 1,
    at: stamp(),
    by: dbActor(),
    text: text || `${p.number} / 第${p.round}次采购\n${p.name}\n${name}（模拟凭证）`,
  });
}
function dbActor() {
  return (typeof sessionStorage !== 'undefined' && sessionStorage.getItem('tender-demo-actor')) || actors[0];
}
export function log(p: Row, s: string, by = dbActor()) {
  p.events.unshift({ at: stamp(), by, text: s });
}
function seed() {
  const templates = methods.map(template);
  const owners: Row[] = ['示范建设单位', '示范水务公司'].map((name, i) => ({
    id: 'o' + i,
    name,
    code: 'YZ00' + i,
    contact: '示范联系人',
    ratings: [],
    history: [],
  }));
  const contracts: Row[] = owners.map((o, i) => ({
    id: 'c' + i,
    ownerId: o.id,
    number: 'HT-2026-00' + (i + 1),
    kind: '年度开口',
    mode: i ? '固定' : '费率',
    rate: 1,
    amount: 6000,
  }));
  const projects: Row[] = ['河道综合整治勘察', '园区建设监理', '校园维修工程', '道路工程造价咨询', '泵站设备采购'].map((name, i) => {
    const p = blank('HX26-' + ['ZB', 'XB', 'TP', 'JJ', 'ZJ'][i] + '-000' + (i + 1), templates[i]);
    Object.assign(p, {
      name,
      ownerId: owners[i % 2].id,
      ownerName: owners[i % 2].name,
      contractId: contracts[i % 2].id,
      budget: 300000 + i * 80000,
      manager: actors[i % 2],
      due: day(i - 1),
      node: [1, 2, 3, 7, 7][i],
    });
    p.done = Array.from({ length: p.node - 1 }, (_, j) => j + 1);
    if (p.node >= 2) {
      material(p, 2, '采购文件定稿');
      Object.assign(p.proc, { status: i === 1 ? '待审核' : '已通过', version: 1, finalDate: day(-2) });
    }
    if (i >= 3) {
      for (const n of defaults.filter((n) => n !== '采购文件定稿'))
        material(
          p,
          slots.findIndex((a) => a.includes(n)),
          n
        );
      p.bids = [{ id: 's1', name: '模拟供应商甲', bid: true, price: 200000 }];
      p.review.winner = 's1';
      p.review.price = 200000;
      p.publication.start = day(-2);
      p.expertCount = 4;
      if (i === 4) {
        p.archive.status = '已接收';
        p.done.push(7);
        p.archive.sealed = clone(p.files);
        p.archive.receiver = '档案接收员';
      }
    }
    log(p, '初始化演示样卷');
    return p;
  });
  return { projects, owners, contracts, templates, favorites: [] as Row[], audit: [] as Row[], seq: 5 };
}
const key = 'jeecg:tender-business:demo:v1';
function load() {
  try {
    const s = localStorage.getItem(key);
    if (s) return JSON.parse(s) as ReturnType<typeof seed>;
  } catch {}
  return seed();
}
export const db = reactive(load());
watch(db, (s) => localStorage.setItem(key, JSON.stringify(s)), { deep: true });
export const projectById = (id: unknown) => db.projects.find((p) => p.id === id);
export function create(src?: Row, retry = false) {
  const m = src?.method || methods[0],
    t = db.templates.find((x) => x.method === m)!;
  const number =
    retry && src ? src.number : `HX${day().slice(2, 4)}-${['ZB', 'XB', 'TP', 'JJ', 'ZJ'][methods.indexOf(m)]}-${String(++db.seq).padStart(4, '0')}`;
  const p = blank(number, src?.config || t);
  if (src) p.name = src.name + (retry ? '' : '（副本）');
  if (retry && src) {
    Object.assign(p, {
      round: Math.max(...db.projects.filter((x) => x.number === number).map((x) => x.round)) + 1,
      ownerId: src.ownerId,
      ownerName: src.ownerName,
      contractId: src.contractId,
      manager: src.manager,
    });
  }
  log(p, retry ? '流标重采' : src ? '复制同类项目模板' : '新建立项');
  db.projects.unshift(p);
  return p;
}
export function fee(p: Row) {
  const c = p.contractSnapshot || db.contracts.find((x) => x.id === p.contractId);
  if (!c) return 0;
  return c.mode === '费率' ? Math.round(Number(p.budget || 0) * Number(c.rate || 0)) / 100 : Number(c.amount || 0);
}
export const receivable = (p: Row) => (p.review.failed ? 0 : Number(p.charge ?? fee(p)));
export function checklist(p: Row) {
  return slots.flatMap((a, node) =>
    a.map((name) => ({
      node,
      name,
      required: p.config.required.includes(name),
      present: p.files.some((f: Row) => f.name === name) || (name === '公告凭证' && !!p.proc.link),
    }))
  );
}
export function archiveAction(p: Row, action: string, receiver?: string) {
  if (action === '封存') {
    if (p.archive.status !== '未归档' || p.node !== 7 || p.done.length < 6 || checklist(p).some((x) => x.required && !x.present))
      throw Error('尚有未完成节点或缺少必备材料');
    p.archive.sealed = clone(p.files);
    p.archive.manifest = clone(checklist(p));
    p.archive.status = '已封存';
    p.archive.at = stamp();
    p.done.push(7);
  } else if (action === '移交') {
    if (p.archive.status !== '已封存' || !receiver) throw Error('请选择接收人');
    Object.assign(p.archive, { status: '待接收', receiver, sent: stamp(), sender: dbActor() });
  } else {
    if (p.archive.status !== '待接收' || dbActor() !== p.archive.receiver) throw Error('请切换至指定接收人');
    p.archive.status = '已接收';
    p.archive.received = stamp();
  }
  log(p, action + '卷宗');
}
export function download(name: string, text: string) {
  const a = document.createElement('a'),
    url = URL.createObjectURL(new Blob(['﻿', text], { type: 'text/plain;charset=utf-8' }));
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
export function audit(text: string) {
  db.audit.unshift({ at: stamp(), by: dbActor(), text });
}
export function tsv(rows: string[][]) {
  return rows
    .map((r) =>
      r
        .map((v) =>
          String(v ?? '')
            .replace(/[\t\r\n]/g, ' ')
            .replace(/^[=+@-]/, (m) => "'" + m)
        )
        .join('\t')
    )
    .join('\n');
}
