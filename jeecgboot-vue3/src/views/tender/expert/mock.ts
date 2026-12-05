import { reactive, watch } from 'vue';
export const now = () => new Date().toLocaleString('zh-CN', { hour12: false });
export const id = (prefix: string) => prefix + '-' + crypto.randomUUID().slice(0, 8);
export const copy = <T>(x: T): T => JSON.parse(JSON.stringify(x));
export interface Expert {
  id: string;
  name: string;
  unit: string;
  phone: string;
  identity: string;
  title: string;
  area: string;
  category: string;
  library: string;
  certificate: string;
  avoid: string;
  bad: boolean;
  active: boolean;
  history: string[];
  score: string;
  attendance: string;
}
export interface Category {
  id: string;
  name: string;
  parent: string;
  mapping: string;
  library: string;
  active: boolean;
  order: number;
}
export interface Candidate {
  person: Expert;
  alias: string;
  state: string;
  round: number;
}
export interface Task {
  id: string;
  project: string;
  owner: string;
  purchase: number;
  area: string;
  specialties: string[];
  start: string;
  end: string;
  total: number;
  experts: number;
  owners: number;
  avoid: string;
  state: string;
  phase: string;
  opened: boolean;
  confirmed: boolean;
  round: number;
  ratio: number;
  library: string;
  backup: string;
  rule: number;
  candidates: Candidate[];
  events: string[];
  snapshot: string[];
  leaves: { alias: string; reason: string; valid: boolean; at: string }[];
}
export interface Notice {
  id: string;
  task: string;
  target: string;
  kind: string;
  status: string;
  at: string;
}
export function blankTask(): Task {
  return {
    id: id('SQ'),
    project: '市政工程咨询示范项目',
    owner: '示范建设单位',
    purchase: 1,
    area: '天津',
    specialties: ['工程'],
    start: '',
    end: '',
    total: 5,
    experts: 4,
    owners: 1,
    avoid: '',
    state: '待提交',
    phase: '草稿',
    opened: false,
    confirmed: false,
    round: 0,
    ratio: 2,
    library: '综合专家库',
    backup: '',
    rule: 1,
    candidates: [],
    events: [],
    snapshot: [],
    leaves: [],
  };
}
export function blankExpert(): Expert {
  return {
    id: id('ZJ'),
    name: '',
    unit: '',
    phone: '',
    identity: '',
    title: '工程师',
    area: '天津',
    category: '工程',
    library: '综合专家库',
    certificate: '',
    avoid: '',
    bad: false,
    active: true,
    history: [],
    score: '',
    attendance: '',
  };
}
function seed() {
  const experts = Array.from({ length: 30 }, (_, i) => ({
    ...blankExpert(),
    id: 'ZJ-' + String(i + 1).padStart(3, '0'),
    name: `演示专家${String(i + 1).padStart(2, '0')}`,
    unit: `模拟咨询院${(i % 6) + 1}`,
    phone: '1390000' + String(i + 1).padStart(4, '0'),
    category: i < 22 ? '工程' : '经济',
    area: i < 26 ? '天津' : '北京',
    bad: i === 0,
    active: i !== 1,
    avoid: i === 2 ? '示范建设单位' : '',
  }));
  const task = blankTask();
  task.start = '2027-01-15T09:00';
  task.state = '已提交';
  task.phase = '待抽取';
  task.events = ['演示项目提交抽取申请'];
  return {
    experts,
    categories: [
      { id: 'GC', name: '工程', parent: '', mapping: '工程', library: '综合专家库', active: true, order: 1 },
      { id: 'JJ', name: '经济', parent: '', mapping: '经济', library: '综合专家库', active: true, order: 2 },
    ] as Category[],
    categoryVersions: [] as string[],
    tasks: [task],
    notices: [] as Notice[],
    rules: [{ version: 1, ratio: 2, banBad: true, at: now() }],
    audit: [] as string[],
  };
}
const key = 'jeecg:tender-expert:demo:v1';
function load() {
  try {
    const raw = localStorage.getItem(key);
    if (raw) return JSON.parse(raw) as ReturnType<typeof seed>;
  } catch {}
  return seed();
}
export const db = reactive(load());
watch(
  db,
  (v) => {
    try {
      localStorage.setItem(key, JSON.stringify(v));
    } catch {
      console.warn('专家库演示数据未保存到本机');
    }
  },
  { deep: true, flush: 'sync' }
);
export const activeRule = () => db.rules[db.rules.length - 1];
export const accepted = (t: Task) => t.candidates.filter((c) => c.state === '确认参加');
export function check(t: Task) {
  const errors = [];
  if (!t.project.trim() || !t.start || !t.area.trim() || !t.specialties.length) errors.push('请填写项目、开始时间、地区和专业');
  if (t.end && t.end < t.start) errors.push('结束时间早于开始时间');
  if (![t.total, t.experts, t.owners].every((v) => Number.isInteger(v) && v >= 0) || t.total < 5 || t.total % 2 !== 1)
    errors.push('委员会人数须为至少5人的奇数，分项为非负整数');
  if (t.total !== t.experts + t.owners) errors.push('总人数与分项之和不符');
  if (3 * t.experts < 2 * t.total) errors.push('专家占比不足2/3');
  if (3 * t.owners > t.total) errors.push('业主评委超出1/3');
  return errors.join('；');
}
function log(t: Task, text: string) {
  t.events.unshift(`${now()}　${text}`);
}
function notice(t: Task, target: string, kind: string, status: string) {
  db.notices.unshift({ id: id('TZ'), task: t.id, target, kind, status, at: now() });
}
export function pool(t: Task) {
  const rule = db.rules.find((r) => r.version === t.rule) || activeRule();
  const base = db.experts.filter(
    (e) =>
      e.active &&
      e.library === t.library &&
      (!rule.banBad || !e.bad) &&
      (!e.avoid || !e.avoid.split(/[，,、]/).includes(t.owner)) &&
      e.unit !== t.owner &&
      !t.avoid.split(/[，,、]/).includes(e.unit) &&
      !t.candidates.some((c) => c.person.id === e.id) &&
      db.categories.some((c) => c.active && c.library === e.library && c.name === e.category)
  );
  return {
    main: base.filter((e) => e.area === t.area && t.specialties.includes(e.category)),
    backup: base.filter((e) => e.area === t.area && !t.specialties.includes(e.category) && e.category === t.backup),
  };
}
function shuffle<T>(arr: T[]) {
  const a = [...arr];
  for (let i = a.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [a[i], a[j]] = [a[j], a[i]];
  }
  return a;
}
export function draw(t: Task) {
  if (!['已提交', '已抽取'].includes(t.state) || !['待抽取', '候选不足'].includes(t.phase)) throw Error('当前任务不可执行抽取');
  const err = check(t);
  if (err) throw Error(err);
  const p = pool(t),
    n = (t.experts - accepted(t).length) * t.ratio;
  if (!Number.isInteger(n) || n <= 0) throw Error('请核对候选比例与缺额');
  const picks = [...shuffle(p.main), ...shuffle(p.backup)].slice(0, n);
  t.round++;
  t.snapshot.unshift(
    `轮次 ${t.round}｜规则 V${t.rule}｜${t.library}｜${t.area}｜主：${t.specialties.join('、')}｜备：${t.backup || '无'}｜比例 1:${t.ratio}｜回避：${t.avoid || '无额外单位'}｜主/备合格 ${p.main.length}/${p.backup.length}`
  );
  for (const e of picks) t.candidates.push({ person: copy(e), alias: '候选' + (t.candidates.length + 1), state: '待通知', round: t.round });
  t.state = '已抽取';
  t.phase = picks.length ? '外呼中' : '候选不足';
  log(t, `第 ${t.round} 轮抽取 ${picks.length} 名候选`);
  if (!picks.length) notice(t, '项目经理', '缺额短信', '已送达');
}
export function call(t: Task, result: string) {
  if (t.phase !== '外呼中') throw Error('当前不在外呼阶段');
  const c = t.candidates.find((x) => x.state === '待通知');
  if (!c) throw Error('没有待通知候选');
  c.state = result;
  notice(t, c.alias, '语音外呼', result);
  log(t, `${c.alias}：${result}`);
  if (result === '确认参加') notice(t, c.alias, '参会提醒短信', '已送达');
  if (accepted(t).length >= t.experts) t.phase = '待回传';
  else if (!t.candidates.some((x) => x.state === '待通知')) {
    t.phase = '候选不足';
    draw(t);
  }
}
export function leave(t: Task, c: Candidate, reason: string, valid: boolean) {
  if (c.state !== '确认参加' || !reason.trim() || t.state === '已取消') throw Error('请选择已确认专家并填写原因');
  t.leaves.unshift({ alias: c.alias, reason, valid, at: now() });
  log(t, `${c.alias} 回拨请假：${valid ? '通过' : '核验失败'}`);
  if (!valid) return;
  c.state = '已请假';
  t.confirmed = false;
  t.state = '已抽取';
  t.phase = t.candidates.some((x) => x.state === '待通知') ? '外呼中' : '候选不足';
  if (t.phase === '候选不足') draw(t);
}
export function returnResult(t: Task) {
  if (t.phase !== '待回传' || accepted(t).length !== t.experts) throw Error('人数未补齐');
  t.state = '结果已回传';
  t.phase = '待项目确认';
  log(t, '名单及补抽轨迹已回传');
}
export const record = log;
export function download(name: string, text: string) {
  const url = URL.createObjectURL(new Blob(['﻿', text], { type: 'text/plain;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
