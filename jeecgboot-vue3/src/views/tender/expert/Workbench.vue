<template>
  <div class="workbench"
    ><a-alert
      type="info"
      show-icon
      message="专家库 · 本地演示环境"
      description="数据仅保存在本浏览器，全部为模拟记录。不会发送短信、拨打电话或写入业务数据库，请勿录入真实个人信息。" /><Master
      v-if="['experts', 'edit', 'profile', 'categories'].includes(page)"
      :key="route.fullPath"
      :page="page" /><Operations v-else :key="route.fullPath" :page="page"
  /></div>
</template>
<script setup lang="ts">
  import { computed } from 'vue';
  import { useRoute } from 'vue-router';
  import Master from './Master.vue';
  import Operations from './Operations.vue';
  const route = useRoute();
  const page = computed(() => route.path.split('/').filter(Boolean).pop() || 'experts');
</script>
<style scoped>
  .workbench {
    padding: 16px;
    display: grid;
    gap: 14px;
  }
  .workbench :deep(.ant-form-item) {
    margin-bottom: 14px;
  }
  .workbench :deep(.bar) {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 10px;
    margin-bottom: 16px;
  }
  .workbench :deep(.fields) {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
    gap: 0 20px;
  }
  .workbench :deep(.ant-card) {
    min-width: 0;
  }
  .workbench :deep(.ant-table-wrapper) {
    overflow: auto;
  }
</style>
