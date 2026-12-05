<template>
  <a-card v-if="page === 'tasks'" title="抽取任务"
    ><template #extra><a-button type="primary" @click="newTask">新建项目申请</a-button></template
    ><div class="bar"
      ><a-input v-model:value="search" allow-clear placeholder="项目 / 申请号 / 地区" style="width: 250px" /><a-select
        v-model:value="filter"
        :options="opts(['全部', ...states])" /></div
    ><a-table row-key="id" :columns="taskCols" :data-source="tasks"
      ><template #bodyCell="{ column, record: r }"
        ><a-tag v-if="column.key === 'state'" color="blue">{{ r.state }}</a-tag
        ><template v-if="column.key === 'quota'">{{ accepted(r).length }} / {{ r.experts }}</template
        ><a-space v-if="column.key === 'actions'" wrap
          ><a @click="go('project', r.id)">项目卡</a><a v-if="canDraw(r)" @click="go('draw', r.id)">配置抽取</a
          ><a @click="go('detail', r.id)">详情</a></a-space
        ></template
      ></a-table
    ></a-card
  >
  <a-card v-else-if="page === 'rules'" title="抽取规则与版本"
    ><a-alert message="委员会至少 5 人且为奇数，专家不少于 2/3，业主代表不超过 1/3；法定校验不可关闭。" show-icon /><a-form
      layout="vertical"
      style="margin-top: 18px"
      ><div class="fields"
        ><a-form-item label="每个待抽名额的候选倍数"><a-input-number v-model:value="ratio" :min="1" :max="10" :precision="0" /></a-form-item
        ><a-form-item label="不良行为专家排除（关闭时仅提示）"><a-switch v-model:checked="ban" /></a-form-item></div
      ><p>试算：4 名待抽专家 → {{ 4 * ratio }} 名候选；启停、利益冲突与回避条件始终校验。</p
      ><a-popconfirm title="发布新版本？已执行任务保留原版本。" @confirm="publish"
        ><a-button type="primary">发布新版本</a-button></a-popconfirm
      ></a-form
    ><a-divider>版本记录</a-divider
    ><a-table
      row-key="version"
      :data-source="[...db.rules].reverse()"
      :columns="
        cols([
          ['version', '版本'],
          ['ratio', '候选倍数'],
          ['at', '生效时间'],
          ['bad', '不良行为处理'],
        ])
      "
      ><template #bodyCell="{ column, record: r }"
        ><template v-if="column.key === 'bad'">{{ r.banBad ? '排除' : '提示' }}</template></template
      ></a-table
    ></a-card
  >
  <a-card v-else-if="page === 'notices'" title="通知记录"
    ><div class="bar"
      ><a-input v-model:value="search" placeholder="申请号 / 通知类型 / 状态" allow-clear style="width: 260px" /><a-tag>本地模拟通道</a-tag></div
    ><a-table
      row-key="id"
      :columns="
        cols([
          ['at', '时间'],
          ['task', '申请号'],
          ['target', '接收对象'],
          ['kind', '通知类型'],
          ['status', '回执'],
          ['actions', '操作'],
        ])
      "
      :data-source="db.notices.filter((n) => [n.task, n.kind, n.status].join(' ').includes(search))"
      ><template #bodyCell="{ column, record: r }"
        ><a-space v-if="column.key === 'actions'"
          ><a @click="receipt = r">回执明细</a><a @click="go('detail', r.task)">任务</a
          ><a v-if="r.status === '发送失败'" @click="retry(r)">重试</a></a-space
        ></template
      ></a-table
    ></a-card
  >
  <a-card v-else :title="{ project: '模拟项目卡 · 专家抽取', draw: '任务配置与执行', detail: '抽取详情与存证', leave: '请假与补抽' }[page]"
    ><template #extra><a @click="go('tasks')">返回抽取任务</a></template
    ><div class="bar"
      ><a-select
        v-model:value="selected"
        style="min-width: 300px"
        :options="db.tasks.map((x) => ({ value: x.id, label: x.project + ' · ' + x.id }))"
      /><a-tag v-if="t" color="blue">{{ t.state }}</a-tag
      ><a-button v-if="page === 'project'" @click="newTask">新建申请</a-button></div
    ><template v-if="t">
      <template v-if="page === 'project'"
        ><a-tabs v-model:active-key="tab"
          ><a-tab-pane key="apply" tab="抽取申请"
            ><a-form layout="vertical"
              ><div class="fields"
                ><a-form-item v-for="[key, label] in taskFields" :key="key" :label="label"
                  ><a-input
                    v-model:value="draft[key]"
                    :disabled="t.state !== '待提交'"
                    :type="['start', 'end'].includes(key) ? 'datetime-local' : 'text'" /></a-form-item
                ><a-form-item label="评标专业"
                  ><a-select
                    mode="multiple"
                    v-model:value="draft.specialties"
                    :disabled="t.state !== '待提交'"
                    :options="opts(specialties)" /></a-form-item
                ><a-form-item v-for="[key, label] in counts" :key="key" :label="label"
                  ><a-input-number
                    v-model:value="draft[key]"
                    :min="0"
                    :precision="0"
                    :disabled="t.state !== '待提交'"
                    @change="key !== 'total' && (draft.total = draft.experts + draft.owners)" /></a-form-item></div></a-form
            ><a-space wrap
              ><template v-if="t.state === '待提交'"
                ><a-button @click="save(false)">暂存草稿</a-button><a-button type="primary" @click="save(true)">提交申请</a-button></template
              ><a-popconfirm
                v-if="['已提交', '待提交'].includes(t.state)"
                title="取消这份申请？"
                @confirm="
                  t.state = '已取消';
                  t.phase = '已取消';
                  record(t, '取消申请');
                "
                ><a-button danger>取消申请</a-button></a-popconfirm
              ><a-button v-if="canDraw(t)" @click="go('draw', t.id)">进入专家库执行</a-button></a-space
            ></a-tab-pane
          ><a-tab-pane key="result" tab="回传结果与确认"
            ><template v-if="t.state === '结果已回传'"
              ><p>采购次数：{{ t.purchase }}　确认参加：{{ accepted(t).length }} 人　项目确认：{{ t.confirmed ? '已确认' : '待确认' }}</p
              ><CandidateTable :task="t" only-confirmed /><div class="bar"
                ><a-button
                  type="primary"
                  :disabled="t.confirmed"
                  @click="
                    t.confirmed = true;
                    t.phase = '项目已确认';
                    record(t, '项目确认使用名单');
                  "
                  >确认使用名单</a-button
                ><a-button @click="printRecord">打印抽取记录</a-button
                ><a-popconfirm
                  v-if="!t.opened"
                  title="切换到已开标演示状态，开放模拟名单展示？"
                  @confirm="
                    t.opened = true;
                    record(t, '模拟登记开标');
                  "
                  ><a-button>模拟登记开标</a-button></a-popconfirm
                ></div
              ></template
            ><a-empty v-else description="尚无有效回传名单" /><a-button v-if="t.phase === '候选不足'" @click="go('draw', t.id)"
              >调整条件并申请补抽</a-button
            ><a @click="go('detail', t.id)"> 查看抽取及请假轨迹</a></a-tab-pane
          ></a-tabs
        ></template
      >
      <template v-else-if="page === 'draw'"
        ><a-descriptions bordered :column="2"
          ><a-descriptions-item label="评审时间">{{ t.start }}</a-descriptions-item
          ><a-descriptions-item label="评委组成">总数 {{ t.total }} / 专家 {{ t.experts }} / 业主 {{ t.owners }}</a-descriptions-item
          ><a-descriptions-item label="回避条件">{{ t.avoid || '无额外单位' }}；排除与 {{ t.owner }} 的利益冲突</a-descriptions-item
          ><a-descriptions-item label="规则版本">V{{ t.rule }}</a-descriptions-item></a-descriptions
        ><a-form layout="vertical" style="margin-top: 16px"
          ><div class="fields"
            ><a-form-item label="库来源"
              ><a-select v-model:value="t.library" :disabled="!canDraw(t)" :options="opts(['综合专家库', '专项专家库'])" /></a-form-item
            ><a-form-item label="地区"><a-input v-model:value="t.area" :disabled="!canDraw(t)" /></a-form-item
            ><a-form-item label="主抽专业"
              ><a-select mode="multiple" v-model:value="t.specialties" :disabled="!canDraw(t)" :options="opts(specialties)" /></a-form-item
            ><a-form-item label="备抽专业"
              ><a-select
                v-model:value="t.backup"
                allow-clear
                :disabled="!canDraw(t)"
                :options="opts(specialties.filter((s) => !t.specialties.includes(s)))" /></a-form-item
            ><a-form-item label="候选比例 1 :"
              ><a-input-number v-model:value="t.ratio" :min="1" :max="10" :precision="0" :disabled="!canDraw(t)" /></a-form-item></div></a-form
        ><p
          >预检：主条件 {{ pool(t).main.length }} 位 / 备条件 {{ pool(t).backup.length }} 位；缺额
          {{ t.experts - accepted(t).length }} 位。候选身份在开标前屏蔽。</p
        ><a-popconfirm title="按当前条件随机生成候选队列？" @confirm="execute"
          ><a-button type="primary" :disabled="!canDraw(t)">确认执行抽取</a-button></a-popconfirm
        ></template
      >
      <template v-else-if="page === 'detail'"
        ><a-descriptions bordered :column="2"
          ><a-descriptions-item label="项目">{{ t.project }}</a-descriptions-item
          ><a-descriptions-item label="当前进度">{{ t.phase }}</a-descriptions-item
          ><a-descriptions-item label="专家名额">{{ accepted(t).length }} / {{ t.experts }}</a-descriptions-item
          ><a-descriptions-item label="轮次 / 身份显示"
            >第 {{ t.round }} 轮 · {{ t.opened ? '已开标' : '开标前屏蔽' }}</a-descriptions-item
          ></a-descriptions
        ><a-divider /><div class="bar"
          ><a-button v-if="canDraw(t)" type="primary" @click="go('draw', t.id)">配置并抽取</a-button
          ><template v-if="t.phase === '外呼中'"
            ><span>模拟下一位回执：</span
            ><a-button v-for="s in ['确认参加', '未接通', '拒接']" :key="s" @click="act(() => call(t!, s))">{{ s }}</a-button></template
          ><a-button v-if="t.phase === '待回传'" type="primary" @click="act(() => returnResult(t!))">回传名单</a-button
          ><a-button @click="go('leave', t.id)">请假与补抽</a-button><a-button @click="go('project', t.id, 'result')">项目确认</a-button
          ><a-button @click="printRecord">打印存证</a-button></div
        ><a-tabs
          ><a-tab-pane key="queue" tab="候选与外呼"><CandidateTable :task="t" /></a-tab-pane
          ><a-tab-pane key="rules" tab="规则快照"><a-list :data-source="t.snapshot" /></a-tab-pane
          ><a-tab-pane key="log" tab="过程记录"><a-list :data-source="t.events" /></a-tab-pane></a-tabs
      ></template>
      <template v-else
        ><p>任务状态：{{ t.phase }}　缺额：{{ t.experts - accepted(t).length }} 人。演示回拨按键后，核码通过才释放名额。</p
        ><div class="bar"
          ><a-select v-model:value="alias" placeholder="已确认候选" style="width: 160px" :options="opts(accepted(t).map((c) => c.alias))" /><a-select
            v-model:value="reason"
            :options="opts(['时间冲突', '身体原因', '其他原因'])"
          /><a-select v-model:value="verify" :options="opts(['核验通过', '核验失败'])" /><a-button type="primary" @click="applyLeave"
            >模拟回拨请假</a-button
          ><a-button v-if="t.phase === '候选不足'" @click="go('draw', t.id)">调整补抽条件</a-button
          ><a @click="go('detail', t.id)">查看顺延与外呼</a></div
        ><a-table
          :data-source="t.leaves"
          :row-key="(r: any) => r.at + r.alias + r.reason"
          :columns="
            cols([
              ['at', '发起时间'],
              ['alias', '候选标识'],
              ['reason', '原因'],
              ['valid', '核验结果'],
            ])
          "
          ><template #bodyCell="{ column, record: r }"
            ><template v-if="column.key === 'valid'">{{ r.valid ? '通过' : '失败' }}</template></template
          ></a-table
        ></template
      > </template
    ><a-empty v-else description="未找到申请"
  /></a-card>
  <a-modal :open="!!receipt" title="模拟通道回执" :footer="null" @cancel="receipt = null"
    ><template v-if="receipt"
      ><p>流水号：{{ receipt.id }}</p
      ><p>{{ receipt.at }} · {{ receipt.kind }} · {{ receipt.target }} · {{ receipt.status }}</p
      ><a-button v-if="receipt.kind.includes('短信') && receipt.status === '已送达'" @click="receipt.status = '发送失败'"
        >模拟发送失败（测试重试）</a-button
      ></template
    ></a-modal
  >
  <a-modal v-model:open="printing" title="抽取凭据预览" width="800px" @ok="doPrint" ok-text="打印">
    <pre class="evidence">{{ evidence }}</pre>
  </a-modal>
</template>
<script setup lang="ts">
  import { computed, ref, watch } from 'vue';
  import { useRoute, useRouter } from 'vue-router';
  import { message } from 'ant-design-vue';
  import CandidateTable from './CandidateTable.vue';
  import {
    db,
    activeRule,
    accepted,
    blankTask,
    call,
    check,
    copy,
    draw,
    leave,
    now,
    pool,
    record,
    returnResult,
    type Task,
    type Notice,
  } from './mock';
  const { page } = defineProps<{ page: string }>();
  const route = useRoute(),
    router = useRouter();
  const go = (p: string, id?: string, tab?: string) => router.push({ path: '/tender-expert/' + p, query: { id, tab } });
  const selected = ref(String(route.query.id || db.tasks[0]?.id || ''));
  const t = computed(() => db.tasks.find((x) => x.id === selected.value));
  const tab = ref(String(route.query.tab || 'apply'));
  const draft = ref(copy(t.value || blankTask()));
  watch(t, (x) => {
    if (x) {
      draft.value = copy(x);
      alias.value = undefined;
    }
  });
  const search = ref(''),
    filter = ref('全部'),
    states = ['待提交', '已提交', '已抽取', '结果已回传', '已取消'];
  const tasks = computed(() =>
    db.tasks.filter((t) => [t.id, t.project, t.area].join(' ').includes(search.value) && (filter.value === '全部' || filter.value === t.state))
  );
  const opts = (a: string[]) => a.map((value) => ({ label: value, value }));
  const cols = (a: string[][]) => a.map(([dataIndex, title]) => ({ dataIndex, key: dataIndex, title }));
  const taskCols = cols([
    ['id', '申请号'],
    ['project', '项目名称'],
    ['purchase', '采购次数'],
    ['start', '评审开始'],
    ['state', '申请状态'],
    ['phase', '执行进度'],
    ['quota', '已确认 / 目标'],
    ['actions', '操作'],
  ]);
  const taskFields = [
    ['project', '项目名称'],
    ['owner', '招标人'],
    ['start', '评审开始（必填）'],
    ['end', '预计结束（选填）'],
    ['area', '评标地区'],
    ['avoid', '额外回避单位（逗号分隔）'],
  ] as const;
  const counts = [
    ['experts', '评标专家人数'],
    ['owners', '业主代表人数'],
    ['total', '评委会总人数'],
    ['purchase', '采购次数'],
  ] as const;
  const specialties = computed(() => db.categories.filter((c) => c.active).map((c) => c.name));
  const alias = ref<string>(),
    reason = ref('时间冲突'),
    verify = ref('核验通过'),
    printing = ref(false),
    receipt = ref<Notice | null>(null);
  const ratio = ref(activeRule().ratio),
    ban = ref(activeRule().banBad);
  function newTask() {
    const x = blankTask();
    db.tasks.unshift(x);
    go('project', x.id);
  }
  function canDraw(x: Task) {
    return ['待抽取', '候选不足'].includes(x.phase);
  }
  function save(submit: boolean) {
    if (!t.value || t.value.state !== '待提交') return;
    const x = draft.value;
    if (submit) {
      const err = check(x);
      if (err) return message.warning(err);
    }
    Object.assign(t.value, copy(x));
    if (submit) {
      t.value.state = '已提交';
      t.value.phase = '待抽取';
      t.value.rule = activeRule().version;
      t.value.ratio = activeRule().ratio;
    }
    record(t.value, submit ? '提交抽取申请' : '暂存申请');
    message.success(submit ? '已提交，可进入专家库执行' : '草稿已保存');
  }
  function act(fn: () => void) {
    try {
      fn();
      message.success('操作已记录');
    } catch (e) {
      message.warning((e as Error).message);
    }
  }
  function execute() {
    if (t.value)
      act(() => {
        draw(t.value!);
        go('detail', t.value!.id);
      });
  }
  function applyLeave() {
    if (!t.value) return;
    const c = t.value.candidates.find((x) => x.alias === alias.value);
    if (!c) return message.warning('请选择已确认的候选');
    act(() => leave(t.value!, c, reason.value, verify.value === '核验通过'));
    alias.value = undefined;
  }
  function publish() {
    if (!Number.isInteger(ratio.value) || ratio.value < 1 || ratio.value > 10) return message.warning('候选倍数为 1–10 的整数');
    db.rules.push({ version: activeRule().version + 1, ratio: ratio.value, banBad: ban.value, at: now() });
    message.success('新版本已发布');
  }
  function retry(n: Notice) {
    n.status = '已送达';
    n.at = now();
    const x = db.tasks.find((t) => t.id === n.task);
    if (x) record(x, '模拟重试成功：' + n.id);
  }
  const evidence = computed(() => {
    const x = t.value;
    if (!x) return '';
    return [
      x.project + ' · 专家抽取凭据',
      x.id + ' · 采购次数 ' + x.purchase,
      '状态：' + x.state,
      ...x.snapshot,
      ...x.candidates.map(
        (c) => `${c.alias}｜${x.opened ? c.person.name + ' ' + c.person.unit : '身份屏蔽'}｜${c.person.category}｜${c.state}｜第${c.round}轮`
      ),
      ...x.events,
    ].join('\n');
  });
  function printRecord() {
    printing.value = true;
  }
  function doPrint() {
    const w = window.open('', '_blank', 'width=850,height=700');
    if (!w) return message.warning('请允许打印弹窗');
    const pre = w.document.createElement('pre');
    pre.style.whiteSpace = 'pre-wrap';
    pre.textContent = evidence.value;
    w.document.body.append(pre);
    w.document.title = '专家抽取凭据';
    w.print();
    db.audit.unshift(now() + ' 打印 ' + t.value?.id);
    printing.value = false;
  }
</script>
<style scoped>
  .evidence {
    white-space: pre-wrap;
    line-height: 1.8;
  }
</style>
