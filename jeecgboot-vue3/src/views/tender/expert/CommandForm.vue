<template>
  <a-form layout="vertical"
    ><a-form-item v-for="f in fields" :key="f.key" :label="f.label"
      ><a-select
        v-if="['select', 'multi', 'tags'].includes(f.kind)"
        v-model:value="model[f.key]"
        show-search
        option-filter-prop="label"
        :mode="f.kind === 'select' ? undefined : f.kind === 'multi' ? 'multiple' : 'tags'"
        :options="f.options"
        :disabled="f.disabled" /><a-input-number v-else-if="f.kind === 'number'" v-model:value="model[f.key]" :min="0" :precision="0" /><a-switch
        v-else-if="f.kind === 'bool'"
        v-model:checked="model[f.key]" /><a-input v-else v-model:value="model[f.key]" :type="f.kind" :disabled="f.disabled" /></a-form-item
    ><template v-if="groups"
      ><a-divider>分专业名额</a-divider
      ><div v-for="(g, i) in model.groups" :key="i" class="line"
        ><a-input v-model:value="g.region" placeholder="评标地区" /><a-select
          v-model:value="g.category"
          :options="cats"
          placeholder="主专业"
          @change="g.backup = undefined"
        /><a-select
          v-model:value="g.backup"
          allow-clear
          :options="cats.filter((c) => c.value !== g.category && c.library === cats.find((x) => x.value === g.category)?.library)"
          placeholder="备专业"
        /><a-input-number v-model:value="g.count" :min="1" /><a @click="model.groups.splice(i, 1)">移除</a></div
      ><a-button @click="model.groups.push({ count: 1 })">新增抽取组</a-button></template
    ><a-alert v-if="!fields.length && !groups" type="info" message="确认对当前申请执行此操作；不需要重复录入名单。"
  /></a-form>
</template>
<script setup lang="ts">
  import { computed, onMounted, ref } from 'vue';
  import { defHttp } from '/@/utils/http/axios';
  import { message } from 'ant-design-vue';
  const props = defineProps<{ model: Record<string, any>; path: string; detail: any }>();
  const model = computed(() => props.model);
  const cats = ref<any[]>([]),
    rules = ref<any[]>([]),
    a = computed(() => (props.path.includes('/demo-code/') ? 'demo-code' : props.path.split('/').pop())),
    groups = computed(() => ['tasks', 'edit'].includes(a.value || ''));
  const opt = (v: string[]) => v.map((value) => ({ label: value, value }));
  onMounted(async () => {
    try {
      if (['edit', 'tasks', 'expert', 'adjust', 'category'].includes(a.value || ''))
        cats.value = (await defHttp.get({ url: '/tender/expert/choices/category' })).map((r: any) => ({
          label: r.library + ' · ' + r.name,
          value: r.id,
          library: r.library,
        }));
      if (a.value === 'draw')
        rules.value = (await defHttp.get({ url: '/tender/expert/choices/rule' })).map((r: any) => ({
          label: r.name + ' V' + r.revision,
          value: r.id,
        }));
    } catch {
      message.warning('目录读取失败，请检查权限');
    }
  });
  const fields = computed(() => {
    const rows: any[] = [];
    const f = (key: string, label: string, kind = 'text', options?: any[], disabled = false) => rows.push({ key, label, kind, options, disabled });
    const s = a.value;
    const approved = (props.detail?.queue || []).filter((c: any) => c.status === 'YES').map((c: any) => ({ value: c.alias, label: c.alias }));
    if (s === 'expert') {
      for (const [k, l] of [
        ['name', '专家姓名'],
        ['unit', '专家工作单位（外部）'],
        ['title', '职务职称'],
        ['phone', '手机号'],
        ['identity', '身份证号'],
        ['attendance', '实际出勤'],
        ['score', '评分'],
      ])
        f(k, l);
      f('regions', '评标地区', 'tags');
      f('categories', '有效专业目录', 'multi', cats.value);
      f('avoid', '回避单位', 'tags');
      f('certificates', '资质证照', 'tags');
      f('bad', '不良行为', 'bool');
      f('active', '启用', 'bool');
    } else if (s === 'category') {
      f('name', '专业名称');
      f('code', '专业代码');
      f('library', '所属库名称');
      f(
        'parent',
        '上级专业',
        'select',
        cats.value.filter((c) => c.library === model.value.library && c.value !== model.value.id)
      );
      f('mapping', '标准映射');
      f('sort', '排序', 'number');
      f('active', '启用', 'bool');
    } else if (s === 'rule') {
      f('name', '规则名称');
      f('ratio', '候选倍数', 'number');
      f('banBad', '排除不良标记', 'bool');
    } else if (groups.value) {
      const linked = !!props.detail?.linkedProject && s === 'edit';
      f('project', '项目编号', 'text', undefined, linked);
      f('purchase', '采购次数', linked ? 'text' : 'number', undefined, linked);
      f('owner', '招标人', 'text', undefined, linked);
      f('start', '评审开始', 'datetime-local');
      f('end', '预计结束', 'datetime-local');
      for (const [k, l] of [
        ['total', '总人数'],
        ['experts', '评标专家'],
        ['owners', '业主代表'],
      ])
        f(k, l, 'number');
      f('avoid', '额外回避单位', 'tags');
    } else if (s === 'draw') {
      f('ruleId', '适用规则', 'select', rules.value);
    } else if (s === 'call') {
      f('alias', '当前外呼顺位', 'text', undefined, true);
      f('result', '通话结果', 'select', [
        { label: '确认参加', value: 'YES' },
        { label: '拒接', value: 'REJECT' },
        { label: '未接通', value: 'NO_ANSWER' },
      ]);
    } else if (s === 'leave' || s === 'demo-code') {
      f('alias', '已确认参加者', 'select', approved);
      if (s === 'leave') {
        f('code', '请假码');
        f('reason', '请假原因', 'select', opt(['时间冲突', '生病', '利益冲突', '其他']));
      }
    } else if (s === 'sms') {
      f(
        'noticeId',
        '短信流水',
        'select',
        (props.detail.notices || [])
          .filter((n: any) => n.kind.endsWith('SMS') && n.status !== 'DELIVERED')
          .map((n: any) => ({ value: n.id, label: n.target + ' · ' + n.kind + ' · ' + n.at }))
      );
      f('result', '短信回执', 'select', opt(['DELIVERED', 'FAILED']));
    } else if (s === 'adjust') {
      f(
        'group',
        '需补抽的组',
        'select',
        (props.detail.groups || []).map((g: any, i: number) => ({ value: i, label: `第${i + 1}组 · ${g.region}` }))
      );
      f('backup', '备选专业', 'select', cats.value);
      f('backupRegion', '备选地区');
    }
    return rows;
  });
</script>
<style scoped>
  .line {
    display: flex;
    gap: 8px;
    margin-bottom: 12px;
    flex-wrap: wrap;
  }
  .line .ant-input,
  .line .ant-select {
    width: 175px;
  }
</style>
