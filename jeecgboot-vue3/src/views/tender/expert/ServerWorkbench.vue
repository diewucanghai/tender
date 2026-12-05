<template>
  <section style="padding: 16px"
    ><a-alert
      show-icon
      type="info"
      message="后端联调：所有业务记录来自当前登录账号对应的服务端，不读取演示缓存。"
      description="请使用独立测试库及模拟资料。模拟通道不会真实拨号或发送短信。" /><a-card title="专家库后端联调"
      ><a-button v-if="route.query.projectId" @click="router.push({ path: '/tender-business/server', query: { id: route.query.projectId } })"
        >返回本项目继续办理</a-button
      ><a-tabs v-model:active-key="tab" @change="reload"
        ><a-tab-pane key="task" tab="申请与抽取" /><a-tab-pane key="category" tab="专业分类" /><a-tab-pane key="expert" tab="专家档案" /><a-tab-pane
          key="rule"
          tab="规则版本" /></a-tabs
      ><a-space wrap
        ><a-button :loading="busy" @click="reload">刷新</a-button
        ><a-button type="primary" @click="edit()">{{ tab === 'task' ? '新建申请草稿' : '新增' }}</a-button></a-space
      ><a-alert v-if="err" type="error" :message="err" /><a-table row-key="id" :data-source="rows" :columns="columns" :loading="busy"
        ><template #bodyCell="{ column, record: r }"
          ><a v-if="column.key === 'op'" @click="tab === 'task' ? select(r.id) : edit(r)">{{ tab === 'task' ? '办理及查看' : '维护' }}</a></template
        ></a-table
      ></a-card
    ><a-card v-if="selected && tab === 'task'" :title="(detail.project || '申请') + ' · ' + (phases[detail.phase] || detail.phase || '')"
      ><a-space wrap
        ><a-button v-for="a in commands" :key="a[0]" @click="prepare(a[0])">{{ a[1] }}</a-button
        ><a-button @click="evidence">读取归档凭据</a-button></a-space
      ><a-descriptions bordered size="small"
        ><a-descriptions-item label="采购次数">{{ detail.purchase }}</a-descriptions-item
        ><a-descriptions-item label="招标人">{{ detail.owner }}</a-descriptions-item
        ><a-descriptions-item label="当前席位"
          >{{ detail.queue?.filter((c: any) => c.status === 'YES').length || 0 }} / {{ detail.experts }}</a-descriptions-item
        ></a-descriptions
      ><a-table row-key="alias" size="small" :columns="candidateCols" :data-source="detail.queue || []"
        ><template #bodyCell="{ column, record: c }"
          ><template v-if="column.key === 'name'">{{ c.person?.name || '身份屏蔽' }}</template
          ><template v-if="column.key === 'unit'">{{ c.person?.unit || '—' }}</template
          ><template v-if="column.key === 'group'">{{ detail.groups?.[c.group]?.categorySnapshot?.name || '第' + (c.group + 1) + '组' }}</template
          ><template v-if="column.key === 'status'">{{ candidateStates[c.status] || c.status }}</template></template
        ></a-table
      ><a-collapse
        ><a-collapse-panel key="evidence" header="规则快照、通知流水与完整凭据">
          <pre class="payload">{{ JSON.stringify(detail, null, 2) }}</pre>
        </a-collapse-panel></a-collapse
      ></a-card
    ><a-modal v-model:open="modal" :title="title" width="700px" :confirm-loading="busy" @ok="submit"
      ><CommandForm v-if="modal" :model="json" :path="target" :detail="detail" /></a-modal
  ></section>
</template>
<script setup lang="ts">
  import { computed, onMounted, ref } from 'vue';
  import { useRoute, useRouter } from 'vue-router';
  const route = useRoute(),
    router = useRouter();
  import { message } from 'ant-design-vue';
  import CommandForm from './CommandForm.vue';
  import { defHttp } from '/@/utils/http/axios';
  const api = '/tender/expert';
  const tab = ref('task'),
    rows = ref<any[]>([]),
    selected = ref(''),
    detail = ref<any>({}),
    modal = ref(false),
    busy = ref(false),
    err = ref(''),
    json = ref<Record<string, any>>({}),
    title = ref(''),
    target = ref('');
  const get = (p: string) => defHttp.get({ url: api + p });
  const post = (p: string, data: any) => defHttp.post({ url: api + p, data });
  const phases: Record<string, string> = {
    DRAFT: '草稿',
    PENDING: '待抽取',
    CALLING: '外呼中',
    SHORT: '待补充条件',
    READY: '待回传',
    RETURNED: '待项目确认',
    CONFIRMED: '已确认使用',
    CANCELLED: '已取消',
  };
  const candidateStates: Record<string, string> = { WAIT: '待通知', YES: '确认参加', LEAVE: '已请假', REJECT: '已拒绝', NO_ANSWER: '未接通' };
  const candidateCols = [
    ['alias', '顺位'],
    ['name', '姓名'],
    ['unit', '单位'],
    ['group', '专业组'],
    ['round', '轮次'],
    ['status', '参加状态'],
  ].map(([key, title]) => ({ key, title, dataIndex: key }));
  const columns = computed(() =>
    (tab.value === 'task' ? ['id', 'project', 'purchase', 'phase', 'op'] : ['id', 'name', 'revision', 'op']).map((k) => ({
      key: k,
      dataIndex: k,
      title: { id: '记录 ID', name: '名称', revision: '版本', project: '项目', purchase: '采购次数', phase: '进度', op: '操作' }[k],
    }))
  );
  async function run(fn: () => Promise<void>) {
    busy.value = true;
    err.value = '';
    try {
      await fn();
    } catch (e) {
      err.value = '请求失败，请核对接口开关、登录权限与数据：' + String((e as Error).message || e);
    } finally {
      busy.value = false;
    }
  }
  async function reload() {
    selected.value = '';
    detail.value = {};
    rows.value = [];
    await run(async () => {
      rows.value = await get(tab.value === 'task' ? '/tasks' : '/master/' + tab.value);
    });
  }
  async function select(id: string) {
    await run(async () => {
      detail.value = await get('/tasks/' + id);
      selected.value = id;
    });
  }
  function editor(path: string, label: string, b: any) {
    target.value = path;
    title.value = label;
    json.value = JSON.parse(JSON.stringify(b));
    modal.value = true;
  }
  function edit(r?: any) {
    const samples: any = {
      category: { library: '测试库', name: '工程', code: 'GC', mapping: '工程', active: true },
      expert: { name: '测试专家', unit: '测试单位', phone: '13900000001', regions: ['天津'], categories: [], active: true, avoid: [] },
      rule: { name: '测试规则', ratio: 2, banBad: true },
      task: {
        project: '测试项目',
        purchase: 1,
        owner: '测试业主',
        start: '2027-01-15T09:00',
        total: 5,
        experts: 4,
        owners: 1,
        groups: [{ region: '天津', category: '', count: 4 }],
      },
    };
    editor(tab.value === 'task' ? '/tasks' : '/master/' + tab.value, r ? '修改' : '新增', r || samples[tab.value]);
  }
  const commands = computed(() => {
    if (detail.value.sealed) return [];
    const p = detail.value.phase;
    return [
      ...(p === 'DRAFT'
        ? [
            ['edit', '修改草稿'],
            ['submit', '提交申请'],
            ['cancel', '取消'],
          ]
        : []),
      ...(['PENDING', 'SHORT'].includes(p) ? [['draw', '执行抽取']] : []),
      ...(p === 'SHORT' ? [['adjust', '调整备抽条件']] : []),
      ...(p === 'CALLING' ? [['call', '模拟外呼回执']] : []),
      ...(p === 'READY' ? [['return', '回传名单']] : []),
      ...(p === 'RETURNED' ? [['confirm', '确认使用名单']] : []),
      ...(detail.value.queue?.some((c: any) => c.status === 'YES')
        ? [
            ['demo-code', '模拟收取请假码'],
            ['leave', '模拟回拨请假'],
          ]
        : []),
      ...(detail.value.notices?.some((n: any) => n.kind.endsWith('SMS')) ? [['sms', '模拟短信回执']] : []),
      ...(!detail.value.opened ? [['open', '登记开标']] : []),
    ];
  });
  function prepare(a: string) {
    const d = detail.value,
      alias = d.queue?.find((c: any) => c.status === 'YES')?.alias;
    const b: any = { requestId: crypto.randomUUID() };
    if (a === 'draw') b.ruleId = undefined;
    if (a === 'call') Object.assign(b, { alias: [...(d.notices || [])].reverse().find((n: any) => n.kind === 'CALL')?.target, result: 'YES' });
    if (a === 'demo-code') b.alias = alias;
    if (a === 'leave') Object.assign(b, { alias, code: '', reason: '时间冲突' });
    if (a === 'adjust') Object.assign(b, { group: 0, backup: undefined, backupRegion: '天津' });
    if (a === 'sms')
      Object.assign(b, { noticeId: d.notices.find((n: any) => n.kind.endsWith('SMS') && n.status !== 'DELIVERED')?.id, result: 'DELIVERED' });
    if (a === 'edit')
      Object.assign(b, { project: d.project, start: d.start, groups: d.groups, total: d.total, experts: d.experts, owners: d.owners });
    editor('/tasks/' + d.id + '/' + (a === 'demo-code' ? a + '/' + alias : a), commands.value.find((x) => x[0] === a)?.[1] || a, b);
  }
  async function submit() {
    await run(async () => {
      const b = json.value;
      const url = target.value.includes('/demo-code/') ? '/tasks/' + detail.value.id + '/demo-code/' + encodeURIComponent(b.alias) : target.value;
      const out = await post(url, b);
      modal.value = false;
      if (out?.code) message.info('模拟请假码（10分钟有效）：' + out.code, 10);
      else message.success('已保存');
      rows.value = await get(tab.value === 'task' ? '/tasks' : '/master/' + tab.value);
      if (tab.value === 'task') {
        selected.value = out?.id || selected.value;
        detail.value = await get('/tasks/' + selected.value);
      }
    });
  }
  async function evidence() {
    await run(async () => {
      detail.value = await get('/tasks/' + selected.value + '/evidence');
    });
  }
  onMounted(async () => {
    await reload();
    if (typeof route.query.id === 'string') await select(route.query.id);
  });
</script>
<style scoped>
  .payload {
    white-space: pre-wrap;
    overflow-wrap: anywhere;
    max-height: 520px;
    overflow: auto;
  }
  .ant-card {
    margin-top: 12px;
  }
</style>
