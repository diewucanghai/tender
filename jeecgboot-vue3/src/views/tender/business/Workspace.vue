<template>
  <div class="business"
    ><a-alert type="info" show-icon
      ><template #message>招标代理业务 · 本地演示</template
      ><template #description
        >仅处理模拟卷宗，不调用工商、财务或对外发布接口。演示办理人：<a-select
          size="small"
          v-model:value="actor"
          :options="opts(actors)"
          @change="changeActor" /></template></a-alert
    ><ProjectCard v-if="page === 'card'" :key="route.fullPath" /><Subjects
      v-else-if="['owner', 'owners', 'contracts'].includes(page)"
      :page="page"
      :key="route.fullPath"
    /><Analysis v-else-if="['reports', 'fees', 'templates'].includes(page)" :page="page" :key="page" /><a-card v-else :title="pages[page]"
      ><template #extra
        ><a-space
          ><a-button v-if="['projects', 'home'].includes(page)" type="primary" @click="newProject()">新建立项</a-button
          ><a-button v-if="page === 'records'" @click="auditOpen = true">调阅与导出日志</a-button></a-space
        ></template
      ><div class="biz-bar"
        ><a-input allow-clear v-model:value="q" placeholder="项目名称 / 编号 / 业主 / 外部编号" style="width: 270px" /><a-select
          allow-clear
          placeholder="采购方式"
          v-model:value="method"
          :options="opts(methods)"
        /><a-select allow-clear placeholder="负责人" v-model:value="manager" :options="opts(actors.slice(0, 2))" /><a-button
          @click="
            q = '';
            method = undefined;
            manager = undefined;
            scope = '全部';
          "
          >重置</a-button
        ></div
      ><a-radio-group v-if="page === 'home'" v-model:value="scope" :options="['全部', '我的待办', '近三日', '已超期']" option-type="button" /><a-table
        row-key="id"
        :data-source="rows"
        :columns="columns"
        :pagination="{ pageSize: 8 }"
        ><template #bodyCell="{ column, record: p }"
          ><a v-if="column.key === 'name'" @click="card(p)">{{ p.name }}</a
          ><template v-if="column.key === 'node'">{{ nodes[p.node - 1] }}</template
          ><template v-if="column.key === 'status'"
            ><a-tag>{{ page === 'approvals' ? p.proc.status : p.archive.status }}</a-tag></template
          ><template v-if="column.key === 'due'"
            ><a-tag v-if="p.due && p.due < day() && p.archive.status === '未归档'" color="red">超期</a-tag>{{ p.due || '未设置' }}</template
          ><a-space v-if="column.key === 'actions'" wrap
            ><a v-if="page === 'home'" @click="todo(p)">办理</a
            ><template v-else-if="page === 'projects'"
              ><a @click="card(p)">办理</a><a @click="newProject(p)">复制</a><a v-if="p.review.failed" @click="newProject(p, true)">重采</a
              ><a v-if="p.archive.status === '未归档'" @click="openBox(p, '移交负责人')">移交</a></template
            ><a v-else-if="page === 'approvals'" @click="openBox(p, '定稿审核')">{{ p.proc.status === '待审核' ? '办理审核' : '查看记录' }}</a
            ><a v-else @click="openBox(p, '卷宗')">{{ page === 'records' ? '调阅卷宗' : '清单与移交' }}</a></a-space
          ></template
        ></a-table
      ></a-card
    >
    <a-modal :open="!!box" width="840px" :footer="null" :title="box" @cancel="box = ''"
      ><template v-if="active"
        ><p>{{ active.number }} · 第 {{ active.round }} 次 · {{ active.name }}</p
        ><template v-if="box === '移交负责人'"
          ><a-select v-model:value="recipient" :options="opts(actors.slice(0, 2))" /><a-button type="primary" @click="transfer"
            >确认变更负责人</a-button
          ></template
        ><template v-else-if="box === '定稿审核'"
          ><p>定稿日期 {{ active.proc.finalDate }} · 提交版本 V{{ active.proc.version }} · {{ active.proc.status }}</p
          ><a-button v-for="f in active.files.filter((f: any) => f.name === '采购文件定稿')" :key="f.id" @click="readFile(f)"
            >查看定稿 V{{ f.version }}</a-button
          ><a-list :data-source="active.proc.history" /><template v-if="active.proc.status === '待审核'"
            ><a-textarea v-model:value="reason" placeholder="退回时必须填写原因" /><div class="biz-bar"
              ><a-button type="primary" @click="approve(true)">通过</a-button><a-button danger @click="approve(false)">退回</a-button
              ><span>仅演示办理人“业务负责人”可审核</span></div
            ></template
          ></template
        ><template v-else
          ><a-list :data-source="active.archive.manifest || checklist(active)"
            ><template #renderItem="{ item: f }"
              ><a-list-item
                >{{ nodes[f.node - 1] }} / {{ f.name }}
                <a-tag :color="f.present ? 'green' : f.required ? 'red' : 'default'">{{
                  f.present ? '已归集' : f.required ? '缺必备件' : '选填'
                }}</a-tag
                ><a
                  v-if="!f.present && page !== 'records'"
                  @click="
                    box = '';
                    card(active, f.node);
                  "
                  >定位原节点</a
                ></a-list-item
              ></template
            ></a-list
          ><a-divider>卷宗材料与版本</a-divider
          ><a-space wrap
            ><a-button v-for="f in active.archive.sealed || active.files" :key="f.id" @click="readFile(f)"
              >{{ f.name }} V{{ f.version }}</a-button
            ></a-space
          ><p
            >移交人：{{ active.archive.sender || '—' }}　接收人：{{ active.archive.receiver || '—' }}　接收时间：{{
              active.archive.received || '—'
            }}</p
          ><div class="biz-bar"
            ><a-button v-if="active.archive.status === '未归档'" type="primary" @click="archive('封存')">核验并封存</a-button
            ><template v-if="active.archive.status === '已封存'"
              ><a-select v-model:value="recipient" :options="opts(actors)" /><a-button @click="archive('移交')">移交指定接收人</a-button></template
            ><a-button v-if="active.archive.status === '待接收'" @click="archive('接收')">核对并接收</a-button
            ><a-button v-if="active.archive.sealed" @click="pack">导出完整模拟卷宗</a-button></div
          ></template
        ></template
      ></a-modal
    ><a-modal v-model:open="auditOpen" title="调阅与导出日志" :footer="null"
      ><a-list :data-source="db.audit.map((a) => a.at + '　' + a.by + '　' + a.text)" /></a-modal
    ><a-modal
      v-model:open="preview"
      title="模拟材料预览"
      @ok="
        download(file.name + '.txt', file.text);
        audit('下载 ' + file.name);
        preview = false;
      "
      ok-text="下载"
    >
      <pre style="white-space: pre-wrap">{{ file.text }}</pre>
    </a-modal></div
  >
</template>
<script setup lang="ts">
  import { computed, ref, watch } from 'vue';
  import { useRouter, useRoute } from 'vue-router';
  import { message } from 'ant-design-vue';
  import { pages } from '/@/router/routes/businessMock';
  import { db, actors, day, opts, cols, create, methods, nodes, checklist, archiveAction, log, stamp, download, audit, type Row } from './store';
  import ProjectCard from './ProjectCard.vue';
  import Subjects from './Subjects.vue';
  import Analysis from './Analysis.vue';
  const route = useRoute(),
    router = useRouter();
  const page = computed(() => route.path.split('/').pop() as keyof typeof pages);
  const q = ref(''),
    manager = ref<string>(),
    method = ref<string>(),
    scope = ref('全部'),
    actor = ref(sessionStorage.getItem('tender-demo-actor') || actors[0]);
  const changeActor = () => sessionStorage.setItem('tender-demo-actor', actor.value);
  const box = ref(''),
    active = ref<Row>(),
    recipient = ref(actors[3]),
    reason = ref(''),
    auditOpen = ref(false),
    preview = ref(false),
    file = ref<Row>({});
  const rows = computed(() =>
    db.projects.filter((p) => {
      if ((method.value && method.value !== p.method) || (manager.value && manager.value !== p.manager)) return false;
      if (![p.number, p.name, p.ownerName, ...p.external.map((e: Row) => e.code)].join(' ').includes(q.value)) return false;
      switch (page.value) {
        case 'home':
          return (
            p.archive.status !== '已接收' &&
            (scope.value === '全部' ||
              (scope.value === '我的待办' &&
                (p.manager === actor.value || (actor.value === '业务负责人' && p.proc.status === '待审核') || p.archive.receiver === actor.value)) ||
              (scope.value === '已超期' && p.due && p.due < day()) ||
              (scope.value === '近三日' && p.due >= day() && p.due <= day(3)))
          );
        case 'approvals':
          return p.proc.status !== '草稿';
        case 'records':
          return !!p.archive.sealed;
        case 'archives':
          return p.node === 7;
        default:
          return true;
      }
    })
  );
  const columns = cols([
    ['number', '项目编号'],
    ['round', '采购次数'],
    ['name', '项目名称'],
    ['method', '采购方式'],
    ['manager', '负责人'],
    ['node', '当前节点'],
    ['status', '办理状态'],
    ['due', '计划完成'],
    ['actions', '操作'],
  ]);
  function card(p: Row, node?: number) {
    router.push({ path: '/tender-business/card', query: { id: p.id, node: node || p.node } });
  }
  function newProject(p?: Row, retry = false) {
    card(create(p, retry), 1);
  }
  function todo(p: Row) {
    if (p.proc.status === '待审核' && actor.value === '业务负责人') openBox(p, '定稿审核');
    else if (p.node === 7) openBox(p, '卷宗');
    else card(p);
  }
  function openBox(p: Row, b: string) {
    active.value = p;
    box.value = b;
    reason.value = '';
    recipient.value = b === '移交负责人' ? actors.find((a) => a !== p.manager)! : actors[3];
    if (b === '卷宗') audit('调阅 ' + p.number + ' 第' + p.round + '次');
  }
  watch(
    () => route.fullPath,
    () => {
      box.value = '';
      scope.value = '全部';
      q.value = '';
      manager.value = method.value = undefined;
      const p = db.projects.find((p) => p.id === route.query.id);
      if (p && ['approvals', 'archives', 'records'].includes(page.value)) openBox(p, page.value === 'approvals' ? '定稿审核' : '卷宗');
    },
    { immediate: true }
  );
  function transfer() {
    const p = active.value!;
    if (recipient.value === p.manager) return message.warning('请选择不同负责人');
    log(p, `负责人 ${p.manager} → ${recipient.value}`);
    p.manager = recipient.value;
    box.value = '';
  }
  function approve(ok: boolean) {
    const p = active.value!;
    if (actor.value !== '业务负责人') return message.warning('请先切换为业务负责人');
    if (p.proc.status !== '待审核' || (!ok && !reason.value.trim())) return message.warning('退回需说明原因，且仅待审核版本可处理');
    p.proc.status = ok ? '已通过' : '退回';
    p.proc.reason = reason.value;
    p.proc.history.unshift(`${stamp()} ${actor.value} V${p.proc.version} ${p.proc.status} ${reason.value}`);
    log(p, p.proc.history[0]);
    message.success(p.proc.status);
  }
  function archive(s: string) {
    try {
      archiveAction(active.value!, s, recipient.value);
      message.success('已' + s);
    } catch (e) {
      message.warning((e as Error).message);
    }
  }
  function readFile(f: Row) {
    file.value = f;
    preview.value = true;
    audit('预览 ' + active.value?.number + ' ' + f.name);
  }
  function pack() {
    const p = active.value!;
    download(
      p.number + '-' + p.round + '-卷宗.json',
      JSON.stringify(
        {
          项目: p.number,
          采购次数: p.round,
          项目名: p.name,
          主体快照: p.ownerSnapshot || p.ownerName,
          清单: p.archive.manifest || checklist(p),
          材料: p.archive.sealed,
          履历: p.events,
        },
        null,
        2
      )
    );
    audit('导出整卷 ' + p.number);
  }
</script>
<style>
  .business {
    padding: 16px;
    display: grid;
    gap: 14px;
  }
  .business .biz-bar {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 10px;
    margin: 12px 0 16px;
  }
  .business .biz-bar .ant-select {
    min-width: 130px;
  }
  .business .biz-fields {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
    gap: 0 18px;
  }
  .business .ant-table-wrapper {
    overflow: auto;
  }
  .business .ant-card {
    min-width: 0;
  }
</style>
