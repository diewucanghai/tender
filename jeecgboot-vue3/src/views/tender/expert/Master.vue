<template>
  <a-card v-if="page === 'experts'" title="专家档案"
    ><template #extra
      ><a-tag color="blue">{{ db.experts.length }} 位专家</a-tag></template
    ><div class="bar"
      ><a-input v-model:value="q" allow-clear placeholder="姓名 / 编号 / 单位 / 地区 / 专业" style="width: 280px" /><a-select
        v-model:value="status"
        :options="opts(['全部状态', '启用', '停用'])"
      /><a-button
        @click="
          q = '';
          status = '全部状态';
        "
        >重置</a-button
      ></div
    ><div class="bar"
      ><a-button type="primary" @click="go('edit')">新增专家</a-button><a-button @click="importOpen = true">批量导入</a-button
      ><a-button @click="exportRows">导出当前结果</a-button></div
    ><a-table row-key="id" :columns="expertCols" :data-source="rows" :pagination="{ pageSize: 8 }"
      ><template #bodyCell="{ column, record: r }"
        ><template v-if="column.key === 'state'"
          ><a-tag :color="r.active ? 'green' : 'default'">{{ r.active ? '启用' : '停用' }}</a-tag></template
        ><a-space v-if="column.key === 'act'"
          ><a @click="go('profile', r.id)">画像</a><a @click="go('edit', r.id)">编辑</a
          ><a-popconfirm
            title="变更使用状态？历史记录不会被删除。"
            @confirm="
              r.active = !r.active;
              r.history.unshift(now() + ' 调整使用状态');
            "
            ><a>{{ r.active ? '停用' : '启用' }}</a></a-popconfirm
          ></a-space
        ></template
      ></a-table
    ></a-card
  >
  <a-card v-else-if="page === 'edit'" :title="current ? '编辑专家' : '新增专家'"
    ><a-form layout="vertical"
      ><div class="fields"
        ><a-form-item v-for="[key, label] in fields" :key="key" :label="label" :required="['name', 'unit', 'phone', 'area'].includes(key)"
          ><a-input v-model:value="form[key]" /></a-form-item
        ><a-form-item label="专家库"><a-select v-model:value="form.library" :options="opts(libraries)" @change="form.category = ''" /></a-form-item
        ><a-form-item label="评标专业" required
          ><a-select
            v-model:value="form.category"
            :options="opts(db.categories.filter((c) => c.active && c.library === form.library).map((c) => c.name))" /></a-form-item
        ><a-form-item label="不良行为标记"><a-switch v-model:checked="form.bad" /></a-form-item></div
      ><a-space><a-button type="primary" @click="save">保存档案</a-button><a-button @click="go('experts')">返回列表</a-button></a-space></a-form
    ></a-card
  >
  <a-card v-else-if="page === 'profile'" title="专家画像"
    ><template #extra><a @click="go('experts')">返回列表</a></template
    ><template v-if="current"
      ><a-descriptions bordered :column="2"
        ><a-descriptions-item v-for="[key, label] in fields" :key="key" :label="label">{{ current[key] || '未登记' }}</a-descriptions-item
        ><a-descriptions-item label="评标专业">{{ current.category }}</a-descriptions-item
        ><a-descriptions-item label="使用状态">{{ current.active ? '启用' : '停用' }}</a-descriptions-item></a-descriptions
      ><a-tabs
        ><a-tab-pane key="risk" tab="回避与表现"
          ><p
            >回避单位：{{ current.avoid || '无' }}　不良标记：{{ current.bad ? '有' : '无' }}　评分：{{ current.score || '暂无' }}　实际出勤：{{
              current.attendance || '未登记'
            }}</p
          ><a-space
            ><a-button @click="go('edit', current.id)">维护回避与标记</a-button><a-button @click="perf = true">登记评分与出勤</a-button></a-space
          ></a-tab-pane
        ><a-tab-pane key="projects" tab="历史参加"
          ><a-list
            :data-source="
              db.tasks
                .filter((t) => t.opened && t.confirmed && t.candidates.some((c) => c.person.id === current?.id && c.state === '确认参加'))
                .map((t) => t.project + ' · ' + t.id)
            " /></a-tab-pane
        ><a-tab-pane key="hist" tab="变更履历"><a-list :data-source="current.history" /></a-tab-pane></a-tabs></template
    ><a-empty v-else description="未找到专家"
  /></a-card>
  <a-card v-else title="专业分类与映射"
    ><div class="bar"
      ><a-select v-model:value="lib" :options="opts(libraries)" /><a-button type="primary" @click="categoryAction('新增')">新增分类</a-button
      ><a-button @click="versions = true">版本记录</a-button></div
    ><a-table :data-source="tree" row-key="id" default-expand-all-rows :pagination="false" :columns="categoryCols"
      ><template #bodyCell="{ column, record: r }"
        ><template v-if="column.key === 'state'">{{ r.active ? '启用' : '停用' }}</template
        ><a-space v-if="column.key === 'act'" wrap
          ><a v-for="s in ['编辑', '新增子类', '合并', '拆分']" :key="s" @click="categoryAction(s, r)">{{ s }}</a
          ><a-popconfirm title="确定切换分类状态？" @confirm="toggleCategory(r.id)"
            ><a>{{ r.active ? '停用' : '启用' }}</a></a-popconfirm
          ></a-space
        ></template
      ></a-table
    ></a-card
  >
  <a-modal v-model:open="catOpen" :title="op + '专业分类'" @ok="saveCategory"
    ><a-form layout="vertical"
      ><a-form-item v-if="op !== '合并'" :label="op === '拆分' ? '新分类名称（用逗号分隔）' : '分类名称'"
        ><a-input v-model:value="cf.name" /></a-form-item
      ><a-form-item v-if="op === '合并'" label="合并到（同库有效分类）"
        ><a-select
          v-model:value="target"
          :options="
            db.categories
              .filter((c) => c.library === lib && c.active && c.id !== cf.id && !descendants(cf.id).includes(c.id))
              .map((c) => ({ label: c.name, value: c.id }))
          " /></a-form-item
      ><a-form-item label="标准 / 采购专业映射"><a-input v-model:value="cf.mapping" /></a-form-item
      ><a-form-item label="排序"><a-input-number v-model:value="cf.order" :min="1" /></a-form-item></a-form
  ></a-modal>
  <a-modal v-model:open="versions" title="分类变更前快照" :footer="null"
    ><a-collapse
      ><a-collapse-panel v-for="(v, i) in db.categoryVersions" :key="i" :header="v.split('\n')[0]">
        <pre style="white-space: pre-wrap">{{ v.split('\n').slice(1).join('\n') }}</pre>
      </a-collapse-panel></a-collapse
    ><a-empty v-if="!db.categoryVersions.length" description="暂无变更"
  /></a-modal>
  <a-modal v-model:open="perf" title="登记评标表现" @ok="savePerformance"
    ><a-form layout="vertical"
      ><a-form-item label="评分（演示量表 0–100）"><a-input-number v-model:value="score" :min="0" :max="100" /></a-form-item
      ><a-form-item label="实际出勤"><a-select v-model:value="att" :options="opts(['出席', '缺席', '请假'])" /></a-form-item></a-form
  ></a-modal>
  <a-modal v-model:open="importOpen" title="批量导入专家" width="760px" @ok="commitImport" ok-text="确认导入"
    ><p>下载制表符分隔的模板，用 Excel 编辑后保存为 UTF-8 文本，或直接粘贴表格。请仅使用模拟数据。</p
    ><div class="bar"
      ><a-button @click="download('专家模板.tsv', header + '\n演示新人\t模拟单位\t13900009999\t\t天津\tGC')">下载模板</a-button
      ><input type="file" accept=".tsv,.txt" @change="readFile" /></div
    ><a-textarea v-model:value="input" :rows="5" placeholder="粘贴模板（包含表头）" /><p
      >预检：{{ preview.length }} 行，{{ errors.length }} 行有误；有错误时不写入任何行。</p
    ><a-list v-if="errors.length" :data-source="errors" /><a-button v-if="errors.length" @click="download('导入错误.txt', errors.join('\n'))"
      >下载错误清单</a-button
    ></a-modal
  >
</template>
<script setup lang="ts">
  import { computed, ref, reactive } from 'vue';
  import { useRoute, useRouter } from 'vue-router';
  import { message } from 'ant-design-vue';
  import { db, blankExpert, copy, id, now, download, type Category, type Expert } from './mock';
  const props = defineProps<{ page: string }>();
  const route = useRoute(),
    router = useRouter();
  const current = computed(() => db.experts.find((e) => e.id === route.query.id));
  const form = reactive<Expert>(copy(current.value || blankExpert()));
  const go = (p: string, i?: string) => router.push({ path: '/tender-expert/' + p, query: i ? { id: i } : {} });
  const opts = (a: string[]) => a.map((value) => ({ value, label: value }));
  const q = ref(''),
    status = ref('全部状态');
  const libraries = ['综合专家库', '专项专家库'];
  const fields = [
    ['name', '专家姓名'],
    ['unit', '所在单位'],
    ['title', '职务职称'],
    ['phone', '联系电话'],
    ['identity', '身份证号'],
    ['area', '评标地区'],
    ['certificate', '资质证照'],
    ['avoid', '回避单位（逗号分隔）'],
  ] as const;
  const cols = (s: string[][]) => s.map(([dataIndex, title]) => ({ dataIndex, key: dataIndex, title }));
  const expertCols = cols([
    ['id', '专家编号'],
    ['name', '姓名'],
    ['unit', '单位'],
    ['area', '地区'],
    ['category', '专业'],
    ['state', '状态'],
    ['act', '操作'],
  ]);
  const rows = computed(() =>
    db.experts.filter(
      (e) =>
        [e.id, e.name, e.unit, e.area, e.category].join(' ').includes(q.value) &&
        (status.value === '全部状态' || e.active === (status.value === '启用'))
    )
  );
  function validate(e: Expert) {
    return !e.name.trim() || !e.unit.trim() || !e.area.trim()
      ? '姓名、单位及地区不能为空'
      : !/^1\d{10}$/.test(e.phone)
        ? '联系电话格式不正确'
        : e.identity && !/^\d{17}[\dXx]$/.test(e.identity)
          ? '身份证格式不正确'
          : !db.categories.some((c) => c.name === e.category && c.library === e.library && c.active)
            ? '专业不存在或已停用'
            : db.experts.some((x) => x.id !== e.id && e.identity && x.identity === e.identity)
              ? '身份证重复'
              : '';
  }
  function save() {
    const err = validate(form);
    if (err) return message.warning(err);
    form.history.unshift(now() + ' 保存档案');
    if (current.value) Object.assign(current.value, copy(form));
    else db.experts.unshift(copy(form));
    message.success('已保存');
    go('experts');
  }
  const header = '姓名\t单位\t联系电话\t身份证\t评标地区\t专业代码';
  const importOpen = ref(false),
    input = ref('');
  const preview = computed(() =>
    input.value
      .trim()
      .split(/\r?\n/)
      .slice(1)
      .filter(Boolean)
      .map((l) => {
        const [name, unit, phone, identity, area, code] = l.split('\t');
        return {
          ...blankExpert(),
          name: name || '',
          unit: unit || '',
          phone: phone || '',
          identity: identity || '',
          area: area || '',
          category: db.categories.find((c) => c.id === code?.trim() && c.library === '综合专家库')?.name || '',
        };
      })
  );
  const errors = computed(() => {
    const seen = new Set<string>();
    const result = preview.value
      .map((e, i) => {
        const err = validate(e) || (e.identity && seen.has(e.identity) ? '文件内身份证重复' : '');
        if (e.identity) seen.add(e.identity);
        return err ? `第 ${i + 2} 行：${err}` : '';
      })
      .filter(Boolean);
    if (input.value && input.value.trim().split(/\r?\n/)[0] !== header) result.unshift('表头与模板不一致');
    return result;
  });
  async function readFile(ev: Event) {
    const f = (ev.target as HTMLInputElement).files?.[0];
    if (f) input.value = await f.text();
  }
  function commitImport() {
    if (!preview.value.length || errors.value.length) return message.warning('请检查模板及错误清单');
    db.experts.push(...preview.value.map(copy));
    input.value = '';
    importOpen.value = false;
    message.success('导入成功');
  }
  function exportRows() {
    download(
      '专家档案.tsv',
      '编号\t姓名\t单位\t地区\t专业\n' +
        rows.value
          .map((e) =>
            [e.id, e.name, e.unit, e.area, e.category].map((v) => v.replace(/[\r\n\t]/g, ' ').replace(/^[=+@-]/, (m) => "'" + m)).join('\t')
          )
          .join('\n')
    );
    db.audit.unshift(now() + ' 导出档案 ' + rows.value.length + ' 条');
  }
  const perf = ref(false),
    score = ref(85),
    att = ref('出席');
  function savePerformance() {
    if (!current.value) return;
    current.value.score = String(score.value);
    current.value.attendance = att.value;
    current.value.history.unshift(`${now()} 登记表现：${score.value} 分，${att.value}`);
    perf.value = false;
  }
  const lib = ref(libraries[0]),
    catOpen = ref(false),
    versions = ref(false),
    op = ref(''),
    target = ref('');
  const cf = reactive<Category>({ id: '', name: '', parent: '', mapping: '', library: '', active: true, order: 1 });
  const categoryCols = cols([
    ['name', '专业名称'],
    ['id', '代码'],
    ['mapping', '标准映射'],
    ['order', '排序'],
    ['state', '状态'],
    ['act', '操作'],
  ]);
  const tree = computed(() => {
    function branch(parent: string): any[] {
      return db.categories
        .filter((c) => c.library === lib.value && c.parent === parent)
        .sort((a, b) => a.order - b.order)
        .map((c) => {
          const children = branch(c.id);
          return { ...c, ...(children.length ? { children } : {}) };
        });
    }
    return branch('');
  });
  function descendants(k: string): string[] {
    return db.categories.filter((c) => c.parent === k).flatMap((c) => [c.id, ...descendants(c.id)]);
  }
  function toggleCategory(k: string) {
    const c = db.categories.find((c) => c.id === k);
    if (c) {
      version(c.name + ' 状态变更');
      c.active = !c.active;
    }
  }
  function version(label: string) {
    db.categoryVersions.unshift(now() + ' ' + label + '\n' + JSON.stringify(db.categories, null, 2));
  }
  function categoryAction(s: string, r?: Category) {
    op.value = s;
    target.value = '';
    Object.assign(cf, r ? copy(r) : { id: id('FL'), name: '', mapping: '', parent: '', library: lib.value, order: 1, active: true });
    if (s === '新增子类') {
      cf.parent = cf.id;
      cf.id = id('FL');
      cf.name = '';
    }
    if (s === '拆分') cf.name = '';
    catOpen.value = true;
  }
  function saveCategory() {
    const old = db.categories.find((c) => c.id === cf.id);
    const names = cf.name
      .split(/[,，]/)
      .map((n) => n.trim())
      .filter(Boolean);
    if (op.value === '合并') {
      const dst = db.categories.find((c) => c.id === target.value);
      if (!old || !dst) return message.warning('选择合并目标');
      version('合并 ' + old.name);
      old.active = false;
      db.experts.filter((e) => e.library === old.library && e.category === old.name).forEach((e) => (e.category = dst.name));
    } else {
      if (
        !names.length ||
        new Set(names).size !== names.length ||
        names.some((n) => db.categories.some((c) => c.id !== cf.id && c.name === n && c.library === lib.value))
      )
        return message.warning('名称为空或重复');
      if (op.value === '拆分' && names.length < 2) return message.warning('请至少输入两个新分类');
      version(op.value + names.join('、'));
      if (op.value === '拆分' && old) {
        old.active = false;
        names.forEach((name) => db.categories.push({ ...cf, id: id('FL'), name, parent: old.id }));
        message.info('旧分类已停用，请重新分配关联专家');
      } else if (old) {
        db.experts.filter((e) => e.library === old.library && e.category === old.name).forEach((e) => (e.category = cf.name));
        Object.assign(old, cf);
      } else db.categories.push(copy(cf));
    }
    catOpen.value = false;
  }
</script>
