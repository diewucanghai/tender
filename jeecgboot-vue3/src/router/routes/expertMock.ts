import type { AppRouteRecordRaw } from '/@/router/types';
import { LAYOUT } from '/@/router/constant';
const entries = {
  experts: '专家档案',
  edit: '维护专家',
  profile: '专家画像',
  categories: '专业分类',
  tasks: '抽取任务',
  draw: '配置与执行',
  detail: '抽取存证',
  leave: '请假与补抽',
  rules: '抽取规则',
  notices: '通知记录',
  project: '模拟项目卡',
  server: '专家库后端联调',
};
export const expertRoute: AppRouteRecordRaw = {
  path: '/tender-expert',
  name: 'TenderExpertMock',
  component: LAYOUT,
  redirect: '/tender-expert/experts',
  meta: { title: '专家库（演示）', icon: 'ant-design:team-outlined' },
  children: Object.entries(entries).map(([key, title]) => ({
    path: key,
    name: `TenderExpert_${key}`,
    component: key === 'server' ? () => import('/@/views/tender/expert/ServerWorkbench.vue') : () => import('/@/views/tender/expert/Workbench.vue'),
    meta: { title, hideMenu: ['edit', 'profile', 'detail', 'draw'].includes(key), ignoreKeepAlive: true },
  })),
};
