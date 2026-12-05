<template>
  <section class="desk"
    ><a-alert type="info" show-icon message="业务管理后端联调：使用已登录账号及数据库，不读写本地演示缓存。请只在独立开发库使用测试资料。" /><a-card
      title="业务后端联调"
      ><a-tabs v-model:active-key="tab" @change="reload"><a-tab-pane v-for="[k, t] in tabs" :key="k" :tab="t" /></a-tabs
      ><a-space wrap
        ><a-input v-if="tab === 'report'" v-model:value="q" placeholder="项目 / 外部编号 / 业主" /><a-button :loading="busy" @click="reload"
          >查询</a-button
        ><a-button v-if="tab !== 'todo'" type="primary" @click="add">{{ tab === 'report' ? '新建项目' : '新增资料' }}</a-button></a-space
      ><a-alert v-if="error" type="error" :message="error" /><a-table row-key="id" :columns="columns" :data-source="rows"
        ><template #bodyCell="{ column, record: r }"><a v-if="column.key === 'op'" @click="openRow(r)">查看 / 办理</a></template></a-table
      ></a-card
    ><a-card v-if="p" :title="`${p.number} / 第${p.round}次 · ${p.name}`"
      ><p>当前：{{ nodes[p.node - 1] }}　版本 {{ p.rev }}　归档状态 {{ p.archive }}</p
      ><a-space wrap
        ><a-button v-for="[a, t] in actions" :key="a" @click="action(a, t)">{{ t }}</a-button
        ><a-button @click="extra('history')">办理履历</a-button><a-button @click="extra('checklist')">核验清单</a-button
        ><a-button @click="extra('files')">材料版本</a-button
        ><a v-if="p.expertId" @click="router.push({ path: '/tender-expert/server', query: { id: p.expertId, projectId: p.id } })"
          >办理本项目的专家申请</a
        ></a-space
      ><div v-if="p.archive === '未归档'" class="upload"
        ><a-select v-model:value="slot" :options="options(materials)" /><input type="file" @change="choose" /><a-button
          :disabled="!file || !slot"
          @click="upload"
          >上传材料</a-button
        ></div
      ><a-space wrap
        ><a-button v-if="p.archive !== '未归档'" @click="binary('bundle', p.number + '-' + p.round + '.zip')">下载整卷 ZIP</a-button
        ><a-button
          v-for="name in p.node >= 6 && !p.n5.failed ? p.n5.participants : []"
          :key="name"
          @click="binary('letter', name + '-通知书.txt', { name })"
          >{{ name }} · {{ name === p.n5.winner ? '中标' : '未中标' }}通知书</a-button
        ></a-space
      ><a-list v-if="Array.isArray(info) && info.some((v) => v.filename)" :data-source="info"
        ><template #renderItem="{ item: f }"
          ><a-list-item
            >{{ f.name }} V{{ f.version }} · {{ f.filename }} <a @click="binary('files/' + f.id, f.filename)">下载</a></a-list-item
          ></template
        ></a-list
      ><a-collapse
        ><a-collapse-panel key="detail" :header="info ? '查看所选记录' : '查看项目详细数据'">
          <pre>{{ JSON.stringify(info || p, null, 2) }}</pre>
        </a-collapse-panel></a-collapse
      ></a-card
    ><a-modal v-model:open="modal" width="740px" :title="label" ok-text="提交到后端" :confirm-loading="busy" @ok="send"
      ><CommandForm v-if="modal" :model="body" :project="p" :path="path" /></a-modal
  ></section>
</template>
<script setup lang="ts">
  import { computed, onMounted, ref } from 'vue';
  import { useRoute, useRouter } from 'vue-router';
  import CommandForm from './CommandForm.vue';
  const route = useRoute();
  import { defHttp } from '/@/utils/http/axios';
  import { message } from 'ant-design-vue';
  const router = useRouter(),
    api = '/tender/business',
    tabs = [
      ['report', '项目台账'],
      ['todo', '本人待办'],
      ['owner', '招标人'],
      ['contract', '合同'],
      ['template', '模板'],
    ],
    nodes = ['项目建立', '采购文件与公告', '供应商与报价', '专家抽取', '评审结果', '结果公示', '归档'];
  const slotGroups = [
    [],
    ['委托函', '代理合同'],
    ['采购文件定稿', '公告凭证', '澄清答疑'],
    ['开标一览表', '签到表', '响应文件'],
    [],
    ['评审报告'],
    ['公示凭证', '通知书回执', '异议材料'],
  ];
  const tab = ref('report'),
    q = ref(''),
    busy = ref(false),
    error = ref(''),
    rows = ref<any[]>([]),
    p = ref<any>(),
    info = ref<any>(),
    modal = ref(false),
    body = ref<Record<string, any>>({}),
    path = ref(''),
    label = ref(''),
    slot = ref(''),
    file = ref<File>();
  const materials = computed(() => slotGroups.slice(0, (p.value?.node || 0) + 1).flat());
  const options = (xs: string[]) => xs.map((value) => ({ label: value, value }));
  const get = (url: string, params?: any) => defHttp.get({ url: api + url, params });
  const post = (url: string, data: any) => defHttp.post({ url: api + url, data });
  const projects = computed(() => ['report', 'todo'].includes(tab.value));
  const columns = computed(() =>
    (projects.value
      ? [
          ['number', '项目编号'],
          ['name', '项目名称'],
          ['round', '采购次数'],
          ['node', '节点'],
          ['archive', '归档状态'],
        ]
      : [
          ['code', '编号/方式'],
          ['name', '名称'],
          ['rev', '版本'],
        ]
    )
      .concat([['op', '操作']])
      .map(([key, title]) => ({ key, title, dataIndex: key }))
  );
  const edit = (url: string, t: string, data: any) => {
    path.value = url;
    label.value = t;
    body.value = JSON.parse(JSON.stringify(data));
    modal.value = true;
  };
  async function run(fn: () => Promise<void>) {
    busy.value = true;
    error.value = '';
    try {
      await fn();
    } catch (e) {
      error.value = String((e as Error).message || e);
    } finally {
      busy.value = false;
    }
  }
  async function load() {
    const r = await get(projects.value ? '/' + tab.value : '/master/' + tab.value, tab.value === 'report' ? { q: q.value } : {});
    rows.value = tab.value === 'report' ? r.rows : r;
  }
  function reload() {
    p.value = info.value = undefined;
    rows.value = [];
    run(load);
  }
  async function openRow(r: any) {
    if (!projects.value) return edit('/master/' + tab.value, '维护资料', r);
    await run(async () => {
      p.value = await get('/projects/' + r.id);
      info.value = undefined;
      slot.value = '';
      file.value = undefined;
    });
  }
  const seeds: any = {
    report: { method: '招标', name: '' },
    owner: { code: '', name: '' },
    contract: { code: '', ownerId: undefined, kind: '年度开口', mode: '费率', rate: 1 },
    template: { code: '招标', noticeType: '招标公告', days: 5, publicDays: 3, limit: 3, required: ['评审报告', '抽取记录'] },
  };
  function add() {
    edit(projects.value ? '/projects' : '/master/' + tab.value, '新增', seeds[tab.value]);
  }
  const actions = computed(() => {
    if (!p.value) return [];
    const n = p.value.node,
      state = p.value.archive,
      review = p.value.n2.status;
    return [
      ...(n < 7 && n !== 4 ? [['save', '暂存']] : []),
      ...(n < 7 ? [['advance', '完成节点']] : []),
      ...(n === 2 && ['草稿', '退回'].includes(review) ? [['submitReview', '送审']] : []),
      ...(n === 2 && review === '待审核'
        ? [
            ['approve', '通过定稿'],
            ['reject', '退回定稿'],
          ]
        : []),
      ...(n === 4 ? [['expert', p.value.expertId ? '取消后重建申请' : '创建专家申请']] : []),
      ...(n >= 5 && state === '未归档' ? [['refreshExpert', '同步重新确认的名单']] : []),
      ...(n === 7 && state === '未归档' ? [['seal', '核验并封存']] : []),
      ...(state === '已封存' ? [['deliver', '选择接收人并移交']] : []),
      ...(state === '待接收' ? [['receive', '确认接收']] : []),
      ...(state === '未归档' ? [['transfer', '变更负责人']] : []),
      ['copy', '复制项目'],
      ...(p.value.n5?.failed ? [['retry', '重采']] : []),
    ];
  });
  function action(a: string, t: string) {
    const x = p.value;
    if (['retry', 'copy'].includes(a)) return edit('/projects', t, { action: a, source: x.id });
    const fields: any = {
      1: { name: x.name, ownerId: '', contractId: '', budget: undefined },
      2: { finalDate: '', media: '公司渠道', published: '', link: '', days: 5 },
      3: { at: '', bids: [] },
      4: {},
      5: { date: '', method: '综合评估法', winner: '', participants: [], rank: [] },
      6: { start: '', days: 3, sent: '' },
    };
    let data: any = {};
    if (['advance', 'save'].includes(a)) data = { ...fields[x.node], ...x['n' + x.node] };
    if (a === 'expert')
      data = { total: 5, experts: 4, owners: 1, start: '', groups: [{ category: x.n1.specialty || undefined, region: x.n1.area || '', count: 4 }] };
    if (a === 'submitReview') data = { finalDate: x.n2.finalDate || '' };
    if (a === 'reject') data = { reason: '' };
    if (a === 'transfer') data = { manager: undefined };
    if (a === 'deliver') data = { receiver: undefined };
    edit('/projects/' + x.id + '/' + a, t, { ...data, rev: x.rev });
  }
  async function send() {
    await run(async () => {
      const out = await post(path.value, body.value);
      if (path.value.startsWith('/projects')) p.value = out;
      info.value = undefined;
      modal.value = false;
      await load();
      message.success('已保存');
    });
  }
  function choose(ev: Event) {
    file.value = (ev.target as HTMLInputElement).files?.[0];
  }
  async function upload() {
    await run(async () => {
      if (!file.value || !slot.value) return;
      const result: any = await defHttp.uploadFile(
        { url: api + '/projects/' + p.value.id + '/files' },
        { file: file.value, name: 'file', data: { slot: slot.value } },
        { isReturnResponse: true }
      );
      if (!result?.success) throw Error(result?.message || '上传失败');
      info.value = await get('/projects/' + p.value.id + '/files');
      message.success('材料已提交');
    });
  }
  async function binary(part: string, name: string, params: any = {}) {
    await run(async () => {
      const blob = await defHttp.get<Blob>(
        { url: api + '/projects/' + p.value.id + '/' + part, responseType: 'blob', params },
        { isTransformResponse: false }
      );
      if (!(blob instanceof Blob) || blob.type.includes('json')) throw Error('材料不可下载，请确认权限及卷宗状态');
      const url = URL.createObjectURL(blob),
        a = document.createElement('a');
      a.href = url;
      a.download = name;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    });
  }
  function extra(s: string) {
    run(async () => {
      info.value = await get('/projects/' + p.value.id + '/' + s);
    });
  }
  onMounted(async () => {
    await run(load);
    if (typeof route.query.id === 'string') await openRow({ id: route.query.id });
  });
</script>
<style scoped>
  .desk {
    display: grid;
    gap: 14px;
    padding: 16px;
  }
  .desk pre {
    max-height: 480px;
    overflow: auto;
    white-space: pre-wrap;
  }
  .upload {
    display: flex;
    gap: 12px;
    margin: 14px 0;
  }
  .upload .ant-select {
    min-width: 180px;
  }
</style>
