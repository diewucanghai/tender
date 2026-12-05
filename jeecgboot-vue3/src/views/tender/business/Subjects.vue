<template>
  <a-card :title="page === 'owner' ? '招标人详情与合作履历' : isContract ? '委托合同台账' : '招标人档案'"
    ><template #extra
      ><a-button v-if="page !== 'owner'" type="primary" @click="edit()">{{ isContract ? '登记合同' : '新增招标人' }}</a-button></template
    ><template v-if="page === 'owner' && owner"
      ><a-descriptions bordered :column="2"
        ><a-descriptions-item v-for="[k, label] in ownerFields" :key="k" :label="label">{{
          owner[k] || '未登记'
        }}</a-descriptions-item></a-descriptions
      ><a-tabs
        ><a-tab-pane key="proj" tab="历史委托"
          ><a-list :data-source="db.projects.filter((p) => p.ownerId === owner.id)"
            ><template #renderItem="{ item: p }"
              ><a-list-item
                ><a @click="go('card', p.id)">{{ p.number }} · {{ p.name }}</a
                >预算 {{ p.budget }} 元 / 应收 {{ receivable(p) }} 元</a-list-item
              ></template
            ></a-list
          ></a-tab-pane
        ><a-tab-pane key="eval" tab="合作评价"
          ><div class="biz-bar"><a-input v-model:value="rating" placeholder="评价合作情况" /><a-button @click="rate">登记评价</a-button></div
          ><a-list :data-source="owner.ratings" /></a-tab-pane
        ><a-tab-pane key="history" tab="变更记录"><a-list :data-source="owner.history" /></a-tab-pane></a-tabs
      ><a @click="go('owners')">返回档案列表</a></template
    ><a-empty v-else-if="page === 'owner'" description="档案不存在" /><template v-else
      ><div class="biz-bar"><a-input v-model:value="q" style="width: 280px" allow-clear placeholder="编号 / 名称 / 行业 / 招标人" /></div
      ><a-table row-key="id" :columns="columns" :data-source="rows"
        ><template #bodyCell="{ column, record: r }"
          ><template v-if="column.key === 'owner'">{{ db.owners.find((o) => o.id === r.ownerId)?.name }}</template
          ><template v-if="column.key === 'count'">{{
            new Set(db.projects.filter((p) => (isContract ? p.contractId === r.id : p.ownerId === r.id)).map((p) => p.number)).size
          }}</template
          ><a-space v-if="column.key === 'actions'"
            ><a @click="edit(r)">维护</a><a v-if="!isContract" @click="go('owner', r.id)">合作履历</a
            ><a v-else @click="related = r">关联项目</a></a-space
          ></template
        ></a-table
      ></template
    ></a-card
  >
  <a-modal v-model:open="open" :title="isContract ? '合同登记' : '招标人信息'" @ok="save" width="760px"
    ><template v-if="isContract"
      ><a-form-item label="招标人"
        ><a-select v-model:value="draft.ownerId" :options="db.owners.map((o) => ({ value: o.id, label: o.name }))" /></a-form-item
      ><Fields :model="draft" :fields="contractFields" /></template
    ><template v-else
      ><Fields :model="draft" :fields="ownerFields" /><a-button @click="lookup">模拟工商匹配预览</a-button
      ><a-alert v-if="diff" :message="'模拟匹配：' + diff" /><a-button
        v-if="diff"
        @click="
          draft.license = diff;
          diff = '';
        "
        >采用匹配值</a-button
      ></template
    ></a-modal
  ><a-modal :open="!!related" title="合同关联项目" :footer="null" @cancel="related = null"
    ><a-list :data-source="db.projects.filter((p) => p.contractId === related?.id)"
      ><template #renderItem="{ item: p }"
        ><a-list-item
          ><a @click="go('card', p.id)">{{ p.name }} / 第{{ p.round }}次</a>应收 {{ receivable(p) }} 元</a-list-item
        ></template
      ></a-list
    ></a-modal
  >
</template>
<script setup lang="ts">
  import { computed, ref } from 'vue';
  import { useRoute, useRouter } from 'vue-router';
  import { message } from 'ant-design-vue';
  import Fields from './Fields.vue';
  import { db, clone, uid, stamp, cols, receivable, type Row } from './store';
  const props = defineProps<{ page: string }>(),
    route = useRoute(),
    router = useRouter();
  const go = (p: string, id?: string) => router.push({ path: '/tender-business/' + p, query: { id } });
  const isContract = computed(() => props.page === 'contracts'),
    owner = computed(() => db.owners.find((o) => o.id === route.query.id));
  const ownerFields = [
    ['code', '招标人代码'],
    ['name', '单位名称'],
    ['principal', '负责人'],
    ['industry', '行业代码'],
    ['license', '营业执照号码'],
    ['bank', '开户银行'],
    ['account', '模拟银行账号'],
    ['capital', '注册资本'],
    ['contact', '联系方式'],
    ['qualification', '资质信息'],
  ];
  const contractFields = [
    ['number', '合同编号'],
    ['kind', '合同类型', ['单次', '年度开口']],
    ['signed', '签订日期', 'date'],
    ['start', '有效期起', 'date'],
    ['end', '有效期止', 'date'],
    ['mode', '收费方式', ['费率', '固定', '按项目累计']],
    ['rate', '预算费率（%）', 'number'],
    ['amount', '固定金额 / 按项目累计单价（元）', 'number'],
    ['remark', '备注', 'memo'],
  ];
  const q = ref(''),
    rating = ref(''),
    diff = ref(''),
    open = ref(false),
    draft = ref<Row>({}),
    related = ref<Row | null>(null);
  const columns = computed(() =>
    cols(
      isContract.value
        ? [
            ['number', '合同编号'],
            ['owner', '委托方'],
            ['kind', '类型'],
            ['mode', '收费方式'],
            ['count', '关联项目数'],
            ['actions', '操作'],
          ]
        : [
            ['code', '主体代码'],
            ['name', '招标人'],
            ['principal', '负责人'],
            ['industry', '行业'],
            ['count', '合作项目数'],
            ['actions', '操作'],
          ]
    )
  );
  const rows = computed(() =>
    (isContract.value ? db.contracts : db.owners).filter((x) =>
      [x.name, x.code, x.industry, x.number, x.contact, db.owners.find((o) => o.id === x.ownerId)?.name].join(' ').includes(q.value)
    )
  );
  function edit(r?: Row) {
    draft.value = r
      ? clone(r)
      : isContract.value
        ? { id: uid(), ownerId: db.owners[0]?.id, mode: '费率', rate: 1, amount: 0, kind: '年度开口' }
        : { id: uid(), history: [], ratings: [] };
    diff.value = '';
    open.value = true;
  }
  function lookup() {
    if (!draft.value.name) return message.warning('先填单位名称');
    diff.value = 'DEMO-' + draft.value.name;
  }
  function save() {
    const d = draft.value,
      a = isContract.value ? db.contracts : db.owners,
      k = isContract.value ? 'number' : 'code';
    if (!d[k]?.trim() || (!isContract.value && !d.name?.trim()) || (isContract.value && !d.ownerId))
      return message.warning('请完善编号、名称或招标人');
    if (a.some((x) => x.id !== d.id && x[k] === d[k])) return message.warning('编号重复');
    if (d.start && d.end && d.end < d.start) return message.warning('有效期起止错误');
    const i = a.findIndex((x) => x.id === d.id);
    if (!isContract.value) d.history.unshift(stamp() + ' 档案保存；原名称：' + (a[i]?.name || '新建'));
    if (i < 0) a.push(clone(d));
    else a[i] = clone(d);
    open.value = false;
    message.success('已保存，不回写历史项目快照');
  }
  function rate() {
    if (owner.value && rating.value.trim()) {
      owner.value.ratings.unshift(stamp() + ' ' + rating.value);
      rating.value = '';
    }
  }
</script>
