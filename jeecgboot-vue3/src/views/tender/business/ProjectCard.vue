<template>
  <a-card v-if="p" :title="p.name"
    ><template #extra><a @click="go('projects')">返回台账</a></template
    ><a-descriptions :column="3"
      ><a-descriptions-item label="项目编号">{{ p.number }} / 第{{ p.round }}次</a-descriptions-item
      ><a-descriptions-item label="负责人">{{ p.manager }}</a-descriptions-item
      ><a-descriptions-item label="归档状态">{{ p.archive.status }}</a-descriptions-item></a-descriptions
    ><a-tabs v-model:active-key="n"
      ><a-tab-pane v-for="(s, i) in nodes" :key="i + 1" :tab="i + 1 + '. ' + s + (p.done.includes(i + 1) ? ' ✓' : '')" /></a-tabs
    ><a-alert v-if="locked" show-icon message="节点未到达或已完成；当前为查阅模式。" />
    <fieldset :disabled="locked" class="nodeform" :inert="locked || undefined"
      ><template v-if="n === 1"
        ><Fields
          :model="p"
          :fields="[
            ['name', '项目名称'],
            ['area', '评标地区'],
            ['specialty', '采购专业'],
            ['budget', '预算/概算（元）', 'number'],
            ['due', '计划完成日期', 'date'],
          ]"
        /><div class="biz-bar"
          >采购方式<a-select v-model:value="p.method" :options="opts(methods)" @change="methodChanged" />招标人<a-select
            v-model:value="p.ownerId"
            :options="db.owners.map((o) => ({ value: o.id, label: o.name }))"
            @change="ownerChanged"
          /><a @click="go('owners')">现场建档</a>合同<a-select
            v-model:value="p.contractId"
            :options="db.contracts.filter((c) => c.ownerId === p.ownerId).map((c) => ({ value: c.id, label: c.number }))"
          /><a @click="go('contracts')">新建合同</a></div
        ><div class="biz-bar"
          >负责人<a-select v-model:value="p.manager" :options="opts(actors.slice(0, 2))" />配合人<a-select
            mode="multiple"
            v-model:value="p.helpers"
            :options="opts(actors)"
            style="min-width: 180px" />测算 {{ fee(p) }} 元 / 调整额<a-input-number v-model:value="p.charge" :min="0" placeholder="不填按测算" /></div
        ><a-button @click="p.external.push({ source: '交易平台', code: '' })">添加外部编号</a-button
        ><div v-for="(e, i) in p.external" :key="i" class="biz-bar"
          ><a-select v-model:value="e.source" :options="opts(['交易平台', '委托方', '其他'])" /><a-input
            v-model:value="e.code"
            style="width: 220px"
          /><a @click="p.external.splice(i, 1)">移除</a></div
        ></template
      >
      <template v-if="n === 2"
        ><Fields :model="p.proc" :disabled="['待审核', '已通过'].includes(p.proc.status)" :fields="[['finalDate', '定稿日期', 'date']]" /><div
          class="biz-bar"
          ><a-tag>{{ p.proc.status }}</a-tag
          ><span>{{ p.proc.reason }}</span
          ><a-button v-if="['草稿', '退回'].includes(p.proc.status)" @click="submitReview">提交定稿审核</a-button
          ><a @click="go('approvals', p.id)">进入审核工作区</a></div
        ><Fields
          :model="p.proc"
          :fields="[
            ['type', '公告类型', ['招标公告', '询比公告', '邀请函', '竞价公告', '直接采购公告', '谈判公告']],
            ['media', '发布媒体'],
            ['published', '发布时间', 'datetime-local'],
            ['days', '公告期（天）', 'number'],
            ['link', '公告留凭链接'],
            ...(p.proc.type === '邀请函' ? [['invited', '邀请函发出时间', 'datetime-local']] : []),
          ]"
      /></template>
      <template v-if="n === 3"
        ><Fields
          :model="p.opening"
          :fields="[
            ['at', '开标时间', 'datetime-local'],
            ['place', '开标地点'],
            ['host', '主持人'],
          ]"
        /><div class="biz-bar"
          ><a-button @click="addBid()">新增供应商</a-button><a-button @click="pasteOpen = true">Excel 粘贴</a-button
          ><input type="datetime-local" v-model="batchTime" /><a-button @click="batchTime && p.bids.forEach((b: any) => (b.received = batchTime))"
            >统一递交时间</a-button
          ></div
        ><a-card v-for="(b, i) in p.bids" :key="b.id" size="small" :title="'供应商 ' + (Number(i) + 1)"
          ><template #extra><a @click="p.bids.splice(i, 1)">移除</a></template
          ><Fields
            :model="b"
            :fields="[
              ['name', '名称'],
              ['code', '统一社会信用代码（模拟）'],
              ['price', '最终报价（元）', 'number'],
              ['contact', '联系人'],
              ['phone', '电话'],
              ['received', '文件递交时间', 'datetime-local'],
              ['remark', '备注/放弃原因'],
            ]"
          /><a-space
            ><a-switch v-model:checked="b.bid" checked-children="投标" un-checked-children="未投标" /><a-button size="small" @click="mockLookup(b)"
              >模拟工商回填</a-button
            ></a-space
          ></a-card
        ></template
      >
      <template v-if="n === 4"
        ><a-descriptions bordered
          ><a-descriptions-item label="申请号">{{ p.expertId || '未申请' }}</a-descriptions-item
          ><a-descriptions-item label="状态">{{ task?.phase || '等待提交' }}</a-descriptions-item></a-descriptions
        ><a-button type="primary" @click="openExpert">{{ p.expertId ? '查看申请及回传结果' : '创建抽取申请' }}</a-button
        ><p>在专家库模拟回传并确认后返回本卡。本节点不允许手工指定评委。</p></template
      >
      <template v-if="n === 5"
        ><Fields
          :model="p.review"
          :fields="[
            ['date', '评标日期', 'date'],
            ['method', '评标方法', ['综合评估法', '最低评标价法', '谈判', '询比评审']],
          ]" /><p
          >参评供应商
          <a-select
            style="min-width: 250px"
            mode="multiple"
            v-model:value="p.review.participants"
            :options="bidOptions"
            @change="participantsChanged" /></p
        ><p><a-switch v-model:checked="p.review.failed" /> 流标</p
        ><Fields v-if="p.review.failed" :model="p.review" :fields="[['reason', '流标原因', 'memo']]" /><template v-else
          ><div class="biz-bar"
            >中标人<a-select v-model:value="p.review.winner" :options="participants" @change="winnerChanged" />成交价<a-input-number
              v-model:value="p.review.price"
              :min="0" />推荐前三名（按选择顺序）<a-select
              mode="multiple"
              v-model:value="p.review.rank"
              :options="participants"
              style="min-width: 200px" /></div></template
      ></template>
      <template v-if="n === 6"
        ><p>评审结论：{{ p.review.failed ? '流标：' + p.review.reason : winnerName }}（从评审结果带入，不可编辑）</p
        ><Fields
          :model="p.publication"
          :fields="[
            ['start', '公示开始日期', 'date'],
            ['days', '公示期（天）', 'number'],
            ['media', '公示媒体'],
            ['sent', '通知书发出日期', 'date'],
          ]"
        /><a-switch v-model:checked="p.publication.objection" /> 有异议<Fields
          v-if="p.publication.objection"
          :model="p.publication"
          :fields="[['summary', '异议摘要', 'memo']]"
        /><div v-if="!p.review.failed" class="biz-bar"
          ><a-button v-for="b in p.bids.filter((b: any) => p.review.participants.includes(b.id))" :key="b.id" @click="letter(b)"
            >{{ b.name }} · {{ b.id === p.review.winner ? '中标' : '未中标' }}通知书</a-button
          ></div
        ></template
      >
      <template v-if="n === 7"
        ><a-list :data-source="checklist(p)"
          ><template #renderItem="{ item: x }"
            ><a-list-item
              >{{ x.name }}
              <a-tag :color="x.present ? 'green' : x.required ? 'red' : 'default'">{{
                x.present ? '已归集' : x.required ? '缺必备件' : '选填'
              }}</a-tag></a-list-item
            ></template
          ></a-list
        ><a-button type="primary" @click="go('archives', p.id)">前往核验、封存与移交</a-button></template
      >
      <div v-if="n < 7" class="biz-bar"
        ><a-select v-model:value="slot" :options="opts(slots[n])" /><a-button
          :disabled="n === 4 || (slot === '采购文件定稿' && ['待审核', '已通过'].includes(p.proc.status))"
          @click="attach"
          >添加模拟凭证版本</a-button
        ><a-button
          @click="
            log(p, '暂存 ' + nodes[n - 1]);
            message.success('草稿已保存在本机');
          "
          >暂存</a-button
        ><a-button type="primary" @click="advance">完成本节点</a-button></div
      ></fieldset
    ><a-tabs
      ><a-tab-pane key="f" tab="节点材料与版本"
        ><a-list :data-source="p.files.filter((f: any) => f.node === n)"
          ><template #renderItem="{ item: f }"
            ><a-list-item
              >{{ f.name }} · V{{ f.version }} · {{ f.at }} <a @click="download(f.name + '.txt', f.text)">下载演示凭据</a></a-list-item
            ></template
          ></a-list
        ></a-tab-pane
      ><a-tab-pane key="h" tab="办理履历"
        ><a-list :data-source="p.events.map((e: any) => `${e.at}　${e.by}　${e.text}`)" /></a-tab-pane></a-tabs></a-card
  ><a-empty v-else description="请从项目台账选择项目" /><a-modal
    v-model:open="pasteOpen"
    title="粘贴 Excel 行：供应商名称、最终报价（Tab 分隔）"
    @ok="paste"
    ><a-textarea v-model:value="raw" :rows="6"
  /></a-modal>
</template>
<script setup lang="ts">
  import { computed, ref, watch } from 'vue';
  import { useRoute, useRouter } from 'vue-router';
  import { message } from 'ant-design-vue';
  import Fields from './Fields.vue';
  import {
    db,
    projectById,
    nodes,
    methods,
    actors,
    opts,
    slots,
    material,
    fee,
    checklist,
    download,
    clone,
    uid,
    log,
    stamp,
    type Row,
  } from './store';
  import { db as expert, blankTask, accepted } from '../expert/mock';
  const route = useRoute(),
    router = useRouter(),
    p = computed(() => projectById(route.query.id)),
    n = ref(Math.max(1, Math.min(7, Number(route.query.node) || p.value?.node || 1))),
    slot = ref(''),
    raw = ref(''),
    batchTime = ref(''),
    pasteOpen = ref(false);
  watch(n, (k) => (slot.value = slots[k]?.[0] || ''), { immediate: true });
  const locked = computed(() => !p.value || n.value !== p.value.node || p.value.archive.status !== '未归档');
  const task = computed(() => expert.tasks.find((t) => t.id === p.value?.expertId));
  const go = (page: string, id?: string) => router.push({ path: '/tender-business/' + page, query: { id } });
  function methodChanged() {
    const x = p.value!;
    x.config = clone(db.templates.find((t) => t.method === x.method)!);
    Object.assign(x.proc, { type: x.config.type, days: x.config.days });
    x.publication.days = x.config.publicDays;
  }
  function ownerChanged() {
    const x = p.value!;
    x.ownerName = db.owners.find((o) => o.id === x.ownerId)?.name || '';
    x.contractId = '';
  }
  function attach() {
    if (!slot.value || locked.value) return;
    material(p.value!, n.value, slot.value);
    log(p.value!, '添加 ' + slot.value);
    message.success('模拟材料已归集');
  }
  function submitReview() {
    const x = p.value!;
    if (!x.proc.finalDate || !x.files.some((f: Row) => f.name === '采购文件定稿')) return message.warning('请填写定稿日期并添加定稿凭证');
    x.proc.status = '待审核';
    x.proc.version++;
    log(x, '提交采购定稿审核 V' + x.proc.version);
  }
  function addBid(name = '', price?: number) {
    p.value!.bids.push({ id: uid(), name, price, bid: true });
  }
  function paste() {
    const rows = raw.value
      .trim()
      .split(/\r?\n/)
      .map((s) => s.split('\t'));
    if (rows.some(([s, v]) => !s.trim() || (v && (!Number.isFinite(+v) || +v < 0)))) return message.warning('存在空名称或无效报价');
    rows.forEach(([s, v]) => addBid(s, v ? +v : undefined));
    raw.value = '';
    pasteOpen.value = false;
  }
  function mockLookup(b: Row) {
    if (!b.name?.trim()) return message.warning('先填名称');
    b.code = 'DEMO-' + b.name;
    message.success('已回填模拟工商记录');
  }
  function openExpert() {
    const x = p.value!;
    if (!x.expertId) {
      const t = blankTask();
      Object.assign(t, { project: x.name, owner: x.ownerName, purchase: x.round, area: x.area, specialties: [x.specialty], opened: !!x.opening.at });
      expert.tasks.unshift(t);
      x.expertId = t.id;
      log(x, '创建专家库申请 ' + t.id);
    }
    router.push({ path: '/tender-expert/project', query: { id: x.expertId } });
  }
  const bidOptions = computed(() => p.value?.bids.filter((b: Row) => b.bid).map((b: Row) => ({ value: b.id, label: b.name })) || []),
    participants = computed(() => bidOptions.value.filter((b: Row) => p.value!.review.participants.includes(b.value))),
    winnerName = computed(() => p.value?.bids.find((b: Row) => b.id === p.value!.review.winner)?.name || '');
  function participantsChanged() {
    const r = p.value!.review;
    if (!r.participants.includes(r.winner)) {
      r.winner = '';
      r.price = null;
    }
    r.rank = r.rank.filter((v: string) => r.participants.includes(v));
  }
  function winnerChanged() {
    const x = p.value!;
    x.review.price = x.bids.find((b: Row) => b.id === x.review.winner)?.price;
  }
  function letter(b: Row) {
    const x = p.value!;
    const kind = b.id === x.review.winner ? '中标' : '未中标';
    download(
      kind + '通知书.txt',
      `${b.name}：\n${x.name}（${x.number} 第${x.round}次）评审结果：${kind}。\n招标人：${x.ownerName}\n发出日期：${x.publication.sent || '待登记'}\n模拟文书`
    );
    log(x, '生成' + kind + '通知书：' + b.name);
  }
  function advance() {
    const x = p.value!,
      k = n.value;
    if (locked.value) return;
    let err = '';
    switch (k) {
      case 1:
        if (!x.name.trim() || !x.ownerId || !x.contractId || !x.manager) err = '请填写名称、招标人、合同及负责人';
        else {
          x.ownerSnapshot = clone(db.owners.find((o) => o.id === x.ownerId)!);
          x.ownerName = x.ownerSnapshot.name;
          x.contractSnapshot = clone(db.contracts.find((c) => c.id === x.contractId)!);
        }
        break;
      case 2:
        if (
          x.proc.status !== '已通过' ||
          !x.proc.published ||
          !x.proc.media ||
          (!x.proc.link && !x.files.some((f: Row) => f.name === '公告凭证')) ||
          (x.proc.type === '邀请函' && !x.proc.invited)
        )
          err = '须先通过审核并登记发布时间、媒体、公告凭证及适用的发函时间';
        break;
      case 3:
        if (
          !x.opening.at ||
          !x.bids.length ||
          x.bids.some((b: Row) => !b.name || (b.bid && (b.price == null || b.price === ''))) ||
          ['开标一览表', '签到表'].some((s) => !x.files.some((f: Row) => f.name === s))
        )
          err = '请完善开标时间、参与供应商/报价及两份开标凭证';
        else x.review.participants = x.bids.filter((b: Row) => b.bid).map((b: Row) => b.id);
        break;
      case 4:
        if (!task.value?.confirmed) err = '请先在专家库完成名单回传与项目确认';
        else {
          x.expertCount = accepted(task.value).length;
          material(x, 4, '抽取记录', task.value.id + ' 已确认 ' + x.expertCount + ' 人\n' + task.value.events.join('\n'));
        }
        break;
      case 5:
        if (
          !x.review.date ||
          !x.files.some((f: Row) => f.name === '评审报告') ||
          (x.review.failed ? !x.review.reason : !winnerName.value || x.review.price == null) ||
          x.review.rank.length > 3
        )
          err = '请登记日期、有效评审结论、最多前三名及必传报告';
        else x.publication.media = x.proc.media;
        break;
      case 6:
        if (!x.publication.start || (x.publication.objection && !x.publication.summary)) err = '请登记公示开始日期，有异议时填写摘要';
        break;
    }
    if (err) return message.warning(err);
    x.done.push(k);
    x.node = k + 1;
    n.value = x.node;
    log(x, '完成 ' + nodes[k - 1]);
    message.success('已进入下一节点');
  }
</script>
<style scoped>
  .nodeform {
    border: 0;
    padding: 12px 0;
    min-width: 0;
  }
</style>
