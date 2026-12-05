<template><a-table row-key="alias" size="small" :data-source="rows" :columns="columns" :pagination="{ pageSize: 8 }" /></template>
<script setup lang="ts">
  import { computed } from 'vue';
  import { accepted, type Task } from './mock';
  const props = defineProps<{ task: Task; onlyConfirmed?: boolean }>();
  const columns = [
    ['alias', '候选标识'],
    ['name', '姓名'],
    ['unit', '单位'],
    ['phone', '联系方式'],
    ['category', '专业'],
    ['round', '轮次'],
    ['state', '参加状态'],
  ].map(([dataIndex, title]) => ({ dataIndex, title }));
  const rows = computed(() =>
    (props.onlyConfirmed ? accepted(props.task) : props.task.candidates).map((c) => ({
      alias: c.alias,
      round: c.round,
      state: c.state,
      category: c.person.category,
      name: props.task.opened ? c.person.name : '开标前屏蔽',
      unit: props.task.opened ? c.person.unit : '—',
      phone: props.task.opened ? c.person.phone : '—',
    }))
  );
</script>
