import type { AppRouteRecordRaw } from '/@/router/types';
import { LAYOUT } from '/@/router/constant';
export const pages = {
  home: '工作台与待办',
  projects: '项目台账',
  card: '项目卡',
  approvals: '采购文件审核',
  owners: '招标人档案',
  owner: '合作履历',
  contracts: '委托合同',
  archives: '归档办理与移交',
  records: '卷宗调阅',
  reports: '业务统计',
  fees: '应收服务费',
  templates: '业务参数配置',
  server: '业务后端联调',
};
export const businessRoute: AppRouteRecordRaw = {
  path: '/tender-business',
  name: 'TenderBusinessMock',
  component: LAYOUT,
  redirect: '/tender-business/home',
  meta: { title: '招标业务（演示）', icon: 'ant-design:project-outlined' },
  children: Object.entries(pages).map(([key, title]) => ({
    path: key,
    name: 'TenderBusiness_' + key,
    component:
      key === 'server' ? () => import('/@/views/tender/business/ServerWorkbench.vue') : () => import('/@/views/tender/business/Workspace.vue'),
    meta: { title, hideMenu: ['card', 'owner'].includes(key), ignoreKeepAlive: true },
  })),
};
