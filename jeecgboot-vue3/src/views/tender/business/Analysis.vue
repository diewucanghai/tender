<template>
  <a-card v-if="page === 'templates'" title="节点、清单与业务参数"
    ><a-select v-model:value="chosen" :options="opts(methods)" /><a-divider>采购方式模板 · 当前 V{{ base.version }}</a-divider
    ><Fields
      :model="draft"
      :fields="[
        ['type', '默认公告类型'],
        ['days', '默认公告期（天）', 'number'],
        ['publicDays', '默认公示期（天）', 'number'],
        ['limit', '节点办理参考时限（天）', 'number'],
      ]" /><p>必备材料（未勾选的保留为选填；业务节点的法定前置校验不受此设置影响）</p
    ><a-checkbox-group v-model:value="draft.required" :options="slots.flat()" /><a-divider /><a-table
      :columns="
        cols([
          ['node', '节点'],
          ['duty', '责任岗'],
          ['rule', '办理原则'],
        ])
      "
      :data-source="nodeRules"
      row-key="node"
      :pagination="false" /><div class="biz-bar"
      ><a-popconfirm title="发布后仅对新立项目生效？" @confirm="publish"><a-button type="primary">发布模板版本</a-button></a-popconfirm
      ><a-button @click="draft = clone(base)">放弃未发布变更</a-button></div
    ><a-list :data-source="base.history"
  /></a-card>
  <a-card v-else :title="page === 'fees' ? '应收代理服务费分析' : '业务统计与自定义查询'"
    ><div class="biz-bar"
      ><a-input v-model:value="f.q" style="width: 210px" placeholder="项目 / 编号 / 招标人" /><a-select
        allow-clear
        placeholder="采购方式"
        v-model:value="f.method"
        :options="opts(methods)"
      /><a-select allow-clear placeholder="负责人" v-model:value="f.manager" :options="opts(actors.slice(0, 2))" /><a-input
        type="date"
        style="width: 148px"
        v-model:value="f.from"
      />至<a-input type="date" style="width: 148px" v-model:value="f.to" /><a-button @click="f = {}">重置</a-button
      ><a-button @click="fav = true">收藏条件</a-button
      ><a-select
        placeholder="加载收藏"
        :value="undefined"
        :options="db.favorites.map((x) => ({ label: x.name, value: x.id }))"
        @change="loadFav"
      /><a-button @click="exportData">导出当前明细</a-button></div
    ><a-alert v-if="f.from && f.to && f.from > f.to" type="warning" message="开始日期晚于结束日期" />
    <template v-if="page === 'reports'"
      ><a-descriptions bordered
        ><a-descriptions-item label="项目（去重）">{{ new Set(rows.map((p) => p.number)).size }}</a-descriptions-item
        ><a-descriptions-item label="采购批次">{{ rows.length }}</a-descriptions-item
        ><a-descriptions-item label="参与供应商（行次）">{{ rows.reduce((s, p) => s + p.bids.length, 0) }}</a-descriptions-item
        ><a-descriptions-item label="确认专家（人次）">{{ rows.reduce((s, p) => s + (p.expertCount || 0), 0) }}</a-descriptions-item
        ><a-descriptions-item label="超期未归档">{{
          rows.filter((p) => p.due && day() > p.due && p.archive.status === '未归档').length
        }}</a-descriptions-item
        ><a-descriptions-item label="待归档缺件">{{
          rows.filter((p) => p.node === 7).reduce((a, p) => a + checklist(p).filter((c) => c.required && !c.present).length, 0)
        }}</a-descriptions-item></a-descriptions
      ><a-tabs v-model:active-key="chart"
        ><a-tab-pane key="bar" tab="采购方式数量" /><a-tab-pane key="pie" tab="采购方式占比" /><a-tab-pane key="line" tab="立项月度趋势" /></a-tabs
      ><component
        v-if="rows.length"
        :is="chart === 'bar' ? Bar : chart === 'pie' ? Pie : Line"
        :key="chart + JSON.stringify(chartRows)"
        :chart-data="chartRows"
        height="250px" /><a-empty v-else description="没有符合条件的项目"
    /></template>
    <template v-else
      ><a-alert type="info" :message="`当前应收合计 ${total.toLocaleString()} 元（经营测算，非已收款）`" /><a-collapse
        ><a-collapse-panel v-for="g in groups" :key="g.id" :header="g.name + ' · ' + g.count + ' 个项目 · ' + g.sum.toLocaleString() + ' 元'"
          ><a-list :data-source="g.contracts"
            ><template #renderItem="{ item: c }"
              ><a-list-item>{{ c.number }} · {{ c.count }} 个项目 · 应收 {{ c.sum.toLocaleString() }} 元</a-list-item></template
            ></a-list
          ></a-collapse-panel
        ></a-collapse
      ><p>演示口径：费率按预算测算；固定/按项目累计使用合同约定的单项目金额，按业主汇总。流标批次按 0 计；正式口径待签认。</p></template
    ><a-table row-key="id" :data-source="rows" :columns="columns"
      ><template #bodyCell="{ column, record: p }"
        ><a v-if="column.key === 'name'" @click="go(p)">{{ p.name }}</a
        ><template v-if="column.key === 'progress'">{{ nodes[p.node - 1] }}</template
        ><template v-if="column.key === 'contract'">{{ contract(p)?.number || '未关联' }}</template
        ><template v-if="column.key === 'auto'">{{ fee(p) }}</template
        ><template v-if="column.key === 'actual'">{{ receivable(p) }}</template
        ><template v-if="column.key === 'vendors'">{{ p.bids.length }}</template></template
      ></a-table
    ></a-card
  ><a-modal v-model:open="fav" title="收藏查询条件" @ok="saveFav"><a-input v-model:value="favName" placeholder="例如：本月招标项目" /></a-modal>
</template>
<script setup lang="ts">
  import { ref, computed, watch } from 'vue';
  import { useRouter } from 'vue-router';
  import { message } from 'ant-design-vue';
  import Bar from '/@/components/chart/Bar.vue';
  import Pie from '/@/components/chart/Pie.vue';
  import Line from '/@/components/chart/SingleLine.vue';
  import Fields from './Fields.vue';
  import {
    db,
    slots,
    nodes,
    actors,
    methods,
    opts,
    cols,
    day,
    clone,
    uid,
    stamp,
    audit,
    download,
    fee,
    receivable,
    tsv,
    checklist,
    type Row,
  } from './store';
  const props = defineProps<{ page: string }>(),
    router = useRouter(),
    f = ref<Row>({}),
    fav = ref(false),
    favName = ref(''),
    chart = ref('bar'),
    chosen = ref(methods[0]);
  const base = computed(() => db.templates.find((t) => t.method === chosen.value)!),
    draft = ref(clone(base.value));
  watch(chosen, () => (draft.value = clone(base.value)));
  const nodeRules = nodes.map((node, i) => ({
    node,
    duty: ['项目经理', '业务负责人', '项目经理', '专家库与经办', '项目经理', '项目经理', '负责人/接收岗'][i],
    rule: ['分派并留存主体快照', '单级审核后方可发布', '开标凭据与报价校验', '回传确认名单', '报告必备', '结论带入不重复录入', '清单核验后移交'][i],
  }));
  function publish() {
    const d = draft.value;
    if (!d.type?.trim() || [d.days, d.publicDays, d.limit].some((n) => !Number.isInteger(n) || n < 1))
      return message.warning('请填写类型及有效正整数天数');
    const v = base.value.version + 1;
    Object.assign(base.value, clone(d), { version: v });
    base.value.history.unshift(`${stamp()} V${v} 发布，必备：${d.required.join('、')}`);
    draft.value = clone(base.value);
    message.success('模板已发布');
  }
  const rows = computed(() =>
    db.projects.filter(
      (p) =>
        (!f.value.method || p.method === f.value.method) &&
        (!f.value.manager || p.manager === f.value.manager) &&
        (!f.value.from || p.created >= f.value.from) &&
        (!f.value.to || p.created <= f.value.to) &&
        [p.name, p.number, p.ownerName].join(' ').includes(f.value.q || '')
    )
  );
  const contract = (p: Row) => p.contractSnapshot || db.contracts.find((c) => c.id === p.contractId);
  const total = computed(() => rows.value.reduce((a, p) => a + receivable(p), 0));
  const groups = computed(() =>
    [...new Set(rows.value.map((p) => p.ownerId))].map((id) => {
      const ps = rows.value.filter((p) => p.ownerId === id);
      return {
        id,
        name: db.owners.find((o) => o.id === id)?.name || '未关联业主',
        sum: ps.reduce((a, p) => a + receivable(p), 0),
        count: new Set(ps.map((p) => p.number)).size,
        contracts: [...new Set(ps.map((p) => p.contractId))].map((cid) => {
          const a = ps.filter((p) => p.contractId === cid);
          return {
            number: contract(a[0])?.number || '未关联',
            count: new Set(a.map((p) => p.number)).size,
            sum: a.reduce((s, p) => s + receivable(p), 0),
          };
        }),
      };
    })
  );
  const chartRows = computed(() =>
    chart.value === 'line'
      ? [...new Set(rows.value.map((p) => p.created.slice(0, 7)))]
          .sort()
          .map((name) => ({ name, value: rows.value.filter((p) => p.created.startsWith(name)).length }))
      : methods.map((name) => ({ name, value: rows.value.filter((p) => p.method === name).length }))
  );
  const columns = computed(() =>
    cols([
      ['number', '项目编号'],
      ['round', '采购次数'],
      ['name', '项目名称'],
      ['ownerName', '业主快照'],
      ...(props.page === 'fees'
        ? [
            ['contract', '合同'],
            ['auto', '测算（元）'],
            ['charge', '调整后金额'],
            ['actual', '应收（元）'],
          ]
        : [
            ['progress', '节点'],
            ['vendors', '供应商行次'],
            ['manager', '负责人'],
          ]),
    ])
  );
  const go = (p: Row) => router.push({ path: '/tender-business/card', query: { id: p.id } });
  function saveFav() {
    if (!favName.value.trim()) return message.warning('请命名');
    db.favorites.push({ id: uid(), name: favName.value, filter: clone(f.value) });
    fav.value = false;
    favName.value = '';
  }
  function loadFav(id: string) {
    f.value = clone(db.favorites.find((x) => x.id === id)!.filter);
  }
  function exportData() {
    const data = rows.value.map((p) => [
      p.number,
      p.round,
      p.name,
      p.ownerName,
      ...(props.page === 'fees' ? [contract(p)?.number, fee(p), p.charge, receivable(p)] : [nodes[p.node - 1], p.bids.length, p.manager]),
    ]);
    download('业务查询.tsv', tsv([columns.value.map((c) => c.title), ...data]));
    audit('导出 ' + props.page + ' ' + rows.value.length + ' 条');
  }
</script>
