<template>
  <a-form layout="vertical"
    ><template v-for="f in schema" :key="f.key"
      ><a-form-item :label="f.label"
        ><JSelectUserByDepartment
          v-if="f.type === 'user' || f.type === 'users'"
          row-key="id"
          label-key="realname"
          :params="{ status: 1 }"
          :is-radio-selection="f.type === 'user'"
          :value="model[f.key]"
          @update:value="(v) => (model[f.key] = f.type === 'users' ? ids(v) : ids(v)[0] || '')" /><JSelectDept
          v-else-if="f.type === 'dept'"
          :multiple="false"
          row-key="id"
          :value="model[f.key]"
          @update:value="(v) => (model[f.key] = ids(v)[0] || '')" /><a-select
          v-else-if="['choice', 'multi'].includes(f.type)"
          :mode="f.type === 'multi' ? 'multiple' : undefined"
          show-search
          allow-clear
          option-filter-prop="label"
          :options="f.options"
          :value="model[f.key]"
          @change="(v) => changed(f.key, v)" /><a-input-number
          v-else-if="f.type === 'number'"
          v-model:value="model[f.key]"
          :min="0"
          style="width: 100%" /><a-switch v-else-if="f.type === 'bool'" v-model:checked="model[f.key]" /><a-input
          v-else
          v-model:value="model[f.key]"
          :type="f.type" /></a-form-item
    ></template>
    <template v-if="node === 1"
      ><a-divider>外部编号</a-divider
      ><div v-for="(r, i) in model.external" :key="i" class="line"
        ><a-select v-model:value="r.source" :options="opt(['交易平台', '委托方', '其他'])" /><a-input
          v-model:value="r.code"
          placeholder="该来源的编号"
        /><a @click="model.external.splice(i, 1)">移除</a></div
      ><a-button @click="(model.external ??= []).push({ source: '交易平台', code: '' })">添加编号</a-button></template
    >
    <template v-if="node === 3"
      ><a-divider>参与供应商（外部单位，不选内部员工）</a-divider
      ><a-card v-for="(b, i) in model.bids" :key="i" size="small"
        ><div class="line"
          ><a-input v-model:value="b.name" placeholder="供应商名称" /><a-switch
            v-model:checked="b.bid"
            checked-children="投标"
            un-checked-children="未投标"
          /><a-input-number v-if="b.bid" v-model:value="b.price" :min="0" placeholder="最终报价" /><a @click="model.bids.splice(i, 1)">移除</a></div
        ><div class="line"
          ><a-input v-model:value="b.code" placeholder="统一社会信用代码" /><a-input v-model:value="b.contact" placeholder="外部联系人" /><a-input
            v-model:value="b.phone"
            placeholder="联系电话" /></div
        ><div class="line"
          ><a-input type="datetime-local" v-model:value="b.received" /><a-input
            v-model:value="b.remark"
            placeholder="放弃原因 / 多轮说明" /></div></a-card
      ><a-button @click="(model.bids ??= []).push({ name: '', bid: true })">新增供应商</a-button
      ><a-textarea v-model:value="pasteText" placeholder="粘贴 Excel：每行名称、最终报价，以 Tab 分隔" /><div class="line"
        ><a-button @click="paste">导入行</a-button><a-input type="datetime-local" v-model:value="batch" /><a-button
          @click="batch && model.bids?.forEach((x: any) => (x.received = batch))"
          >批填递交时间</a-button
        ></div
      ></template
    >
    <template v-if="action === 'expert'"
      ><a-divider>分专业名额</a-divider
      ><div v-for="(g, i) in model.groups" :key="i" class="line"
        ><a-input v-model:value="g.region" placeholder="评标地区" /><a-select
          show-search
          option-filter-prop="label"
          v-model:value="g.category"
          :options="categories"
          placeholder="主抽专业"
        /><a-select
          show-search
          allow-clear
          option-filter-prop="label"
          v-model:value="g.backup"
          :options="categories.filter((c) => c.value !== g.category && c.library === categories.find((x) => x.value === g.category)?.library)"
          placeholder="同库备抽专业"
        /><a-input-number v-model:value="g.count" :min="1" /><a @click="model.groups.splice(i, 1)">移除</a></div
      ><a-button @click="model.groups.push({ region: project?.n1.area, count: 1 })">增加专业组</a-button></template
    >
    <template v-if="kind === 'template'"
      ><a-divider>清单与时限</a-divider><a-checkbox-group v-model:value="model.required" :options="materials" /><p
        >节假日：<a-select mode="tags" v-model:value="model.holidays" placeholder="YYYY-MM-DD，回车确认" style="width: 65%" /></p
      ><div v-for="row in model.stages" :key="row.node" class="line"
        >节点 {{ row.node }} 办理天数 <a-input-number v-model:value="row.limit" :min="1" :max="365" /></div></template
    ><a-alert v-if="!schema.length && !node && action !== 'expert'" type="info" message="请核对项目及办理动作后确认。"
  /></a-form>
</template>
<script setup lang="ts">
  import { computed, ref, watch } from 'vue';
  import { message } from 'ant-design-vue';
  import JSelectUserByDepartment from '/@/components/Form/src/jeecg/components/JSelectUserByDepartment.vue';
  import JSelectDept from '/@/components/Form/src/jeecg/components/JSelectDept.vue';
  import { defHttp } from '/@/utils/http/axios';
  const props = defineProps<{ model: Record<string, any>; path: string; project?: any }>();
  const model = computed(() => props.model),
    action = computed(() => props.path.split('/').pop()),
    kind = computed(() => (props.path.startsWith('/master/') ? action.value : '')),
    node = computed(() => (['save', 'advance'].includes(action.value || '') ? props.project?.node : 0));
  const ids = (v: any): string[] =>
    Array.isArray(v)
      ? v
      : String(v || '')
          .split(',')
          .filter(Boolean);
  const opt = (a: string[]) => a.map((value) => ({ label: value, value }));
  const owners = ref<any[]>([]),
    contracts = ref<any[]>([]),
    categories = ref<any[]>([]),
    batch = ref(''),
    pasteText = ref('');
  const materials = [
    '委托函',
    '代理合同',
    '采购文件定稿',
    '公告凭证',
    '澄清答疑',
    '开标一览表',
    '签到表',
    '响应文件',
    '抽取记录',
    '评审报告',
    '公示凭证',
    '异议材料',
    '通知书回执',
  ];
  const methods = ['招标', '询比', '谈判', '竞价', '直接采购'];
  const choices = async (k: string, owner = '') =>
    (await defHttp.get({ url: '/tender/business/choices/' + k, params: { owner } })).map((x: any) => ({
      label: [x.library, x.name, x.code].filter(Boolean).join(' · '),
      value: x.id,
      library: x.library,
    }));
  watch(
    () => props.model,
    async () => {
      try {
        if (node.value === 1 || kind.value === 'contract') owners.value = await choices('owner');
        if (node.value === 1 && model.value.ownerId) contracts.value = await choices('contract', model.value.ownerId);
        if (node.value === 1 || action.value === 'expert') categories.value = await choices('category');
        if (kind.value === 'template' && !model.value.stages)
          model.value.stages = Array.from({ length: 7 }, (_, i) => ({ node: i + 1, limit: model.value.limit || 3 }));
      } catch {
        message.warning('基础资料加载失败，请核对角色权限并重新打开表单');
      }
    },
    { immediate: true }
  );
  async function changed(key: string, v: any) {
    model.value[key] = v;
    if (key === 'ownerId' && node.value === 1) {
      model.value.contractId = undefined;
      contracts.value = [];
      const list = v ? await choices('contract', v) : [];
      if (model.value.ownerId === v) contracts.value = list;
    }
    if (key === 'participants') {
      if (!v.includes(model.value.winner)) {
        model.value.winner = undefined;
        model.value.price = undefined;
      }
      model.value.rank = (model.value.rank || []).filter((x: string) => v.includes(x));
    }
    if (key === 'winner') model.value.price = props.project?.n3.bids.find((b: any) => b.name === v)?.price;
  }
  function paste() {
    const rows = pasteText.value
      .trim()
      .split(/\r?\n/)
      .map((x) => x.split('\t'));
    if (rows.some(([n, p]) => !n?.trim() || (p && (!Number.isFinite(Number(p)) || Number(p) < 0)))) return message.warning('存在空名称或无效报价');
    (model.value.bids ??= []).push(...rows.map(([name, p]) => ({ name: name.trim(), price: p ? Number(p) : undefined, bid: true })));
    pasteText.value = '';
  }
  const schema = computed(() => {
    const out: any[] = [];
    const field = (key: string, label: string, type = 'text', options?: any[]) => out.push({ key, label, type, options });
    const select = (k: string, l: string, values: string[]) => field(k, l, 'choice', opt(values));
    if (kind.value === 'owner') {
      for (const [k, l] of Object.entries({
        code: '招标人代码',
        name: '单位名称',
        principal: '外部负责人',
        industry: '行业代码',
        license: '营业执照号码',
        bank: '开户银行',
        account: '银行账号',
        capital: '注册资本',
        contact: '外部联系信息',
        qualifications: '资质说明',
      }))
        field(k, l);
    } else if (kind.value === 'contract') {
      field('code', '合同编号');
      field('ownerId', '招标人', 'choice', owners.value);
      select('kind', '合同类型', ['单次', '年度开口']);
      select('mode', '收费方式', ['费率', '固定', '按项目累计']);
      field(model.value.mode === '费率' ? 'rate' : 'amount', model.value.mode === '费率' ? '预算费率（%）' : '每项目金额（元）', 'number');
      for (const [k, l] of [
        ['signed', '签订日期'],
        ['start', '有效期起'],
        ['end', '有效期止'],
      ])
        field(k, l, 'date');
      field('remark', '备注');
    } else if (kind.value === 'template') {
      select('code', '采购方式', methods);
      field('noticeType', '默认公告类型');
      for (const [k, l] of [
        ['days', '公告期'],
        ['publicDays', '公示期'],
        ['limit', '默认办理天数'],
        ['retentionYears', '保管年限'],
      ])
        field(k, l, 'number');
    } else if (action.value === 'projects' && !model.value.source) {
      select('method', '采购方式', methods);
      field('name', '项目名称');
    } else if (action.value === 'transfer' || action.value === 'deliver') {
      field(action.value === 'transfer' ? 'manager' : 'receiver', action.value === 'transfer' ? '新项目负责人' : '指定档案接收人', 'user');
      if (action.value === 'transfer') field('departmentId', '新承办部门（跨部门时可选）', 'dept');
    } else if (action.value === 'reject') field('reason', '退回原因');
    else if (action.value === 'submitReview') {
      field('finalDate', '文件定稿日期', 'date');
      field('reviewerId', '指定业务审核人（选填，留空进入审核岗待办）', 'user');
    } else if (action.value === 'expert') {
      field('start', '评审开始', 'datetime-local');
      field('end', '预计结束', 'datetime-local');
      field('total', '委员会总人数', 'number');
      field('experts', '专家人数', 'number');
      field('owners', '业主代表人数', 'number');
    } else if (node.value === 1) {
      field('name', '项目名称');
      field('managerId', '负责人（留空沿用当前负责人）', 'user');
      field('departmentId', '承办部门（内部组织，选填）', 'dept');
      field('helpers', '配合人（可多选）', 'users');
      field('ownerId', '招标人档案', 'choice', owners.value);
      field('contractId', '该招标人合同', 'choice', contracts.value);
      field('area', '评标地区');
      field('specialty', '项目专业', 'choice', categories.value);
      field('budget', '预算/概算', 'number');
      field('adjusted', '调整后服务费', 'number');
      field('adjustmentReason', '费用调整说明');
      field('due', '计划完成日期', 'date');
    } else if (node.value === 2) {
      field('finalDate', '定稿日期', 'date');
      select('type', '公告类型', ['招标公告', '询比公告', '邀请函', '谈判公告', '竞价公告', '直接采购公告']);
      field('media', '发布媒体');
      field('published', '发布时间', 'datetime-local');
      field('days', '公告期', 'number');
      field('link', '公告留凭链接');
      if (model.value.type === '邀请函') field('invited', '邀请函发出', 'datetime-local');
    } else if (node.value === 3) {
      field('at', '开标时间', 'datetime-local');
      field('place', '开标地点');
      field('host', '内部主持人（选填）', 'user');
    } else if (node.value === 5) {
      field('date', '评标日期', 'date');
      select('method', '评标方法', ['综合评估法', '最低评标价法', '谈判', '询比评审']);
      field('participants', '参评供应商', 'multi', opt((props.project.n3.bids || []).filter((b: any) => b.bid).map((b: any) => b.name)));
      field('failed', '流标', 'bool');
      if (model.value.failed) field('reason', '流标原因');
      else {
        field('winner', '中标人', 'choice', opt(model.value.participants || []));
        field('price', '成交价', 'number');
        field('rank', '前三名（按选择顺序）', 'multi', opt(model.value.participants || []));
      }
    } else if (node.value === 6) {
      field('start', '公示开始', 'date');
      field('days', '公示期', 'number');
      field('media', '公示媒体');
      field('sent', '通知书发出日期', 'date');
      field('objection', '有异议', 'bool');
      if (model.value.objection) field('summary', '异议摘要');
    }
    return out;
  });
</script>
<style scoped>
  .line {
    display: flex;
    align-items: center;
    gap: 8px;
    margin: 8px 0;
    flex-wrap: wrap;
  }
  .line .ant-input,
  .line .ant-select {
    width: 185px;
  }
</style>
