<template>
  <a-form layout="vertical"
    ><div class="biz-fields"
      ><a-form-item v-for="f in fields" :key="f[0]" :label="f[1]"
        ><a-select v-if="Array.isArray(f[2])" v-model:value="model[f[0]]" :disabled="disabled" :options="opts(f[2])" /><a-input-number
          v-else-if="f[2] === 'number'"
          v-model:value="model[f[0]]"
          :min="0"
          :disabled="disabled"
          style="width: 100%" /><a-textarea v-else-if="f[2] === 'memo'" v-model:value="model[f[0]]" :disabled="disabled" /><a-input
          v-else
          v-model:value="model[f[0]]"
          :type="f[2] || 'text'"
          :disabled="disabled" /></a-form-item></div
  ></a-form>
</template>
<script setup lang="ts">
  import { opts, type Row } from './store';
  defineProps<{ model: Row; fields: any[][]; disabled?: boolean }>();
</script>
