export function permissionAllows(permissions, code) {
  const codes = new Set((permissions || []).map(String));
  if (codes.has('*') || codes.has(code)) return true;
  if (typeof code !== 'string' || !code.startsWith('plugin:')) return false;
  const split = code.lastIndexOf(':');
  if (split <= 'plugin:'.length) return false;
  const pluginId = code.slice('plugin:'.length, split);
  const action = code.slice(split + 1);
  if (action === 'view') {
    return codes.has(`plugin:${pluginId}:use`) || codes.has(`plugin:${pluginId}:manage`);
  }
  if (action === 'use') return codes.has(`plugin:${pluginId}:manage`);
  return false;
}

export function can(user, code) {
  if (!user?.isAdmin) return false;
  return Boolean(user.wildcard || permissionAllows(user.permissions, code));
}

export function displayName(user) {
  return user?.nickname || user?.username || '社员';
}

export function roleLevelLabel(level) {
  return (
    {
      SUPER_ADMIN: '超级管理员',
      ADMIN: '管理员',
      USER: '用户',
      GUEST: '访客',
    }[level] || level
  );
}

export function userStatusLabel(status) {
  return status === 'ACTIVE' ? '正常' : status === 'DISABLED' ? '已停用' : status;
}

export function roleStatusLabel(status) {
  return status === 'ACTIVE' ? '启用' : status === 'DEPRECATED' ? '已停用' : status;
}
