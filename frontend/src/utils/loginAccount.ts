/**
 * 登录账户下拉的选中值约定：真实账户是 id 字符串，"不用登录"与"新建登录账号…"是两个哨兵值。
 * 哨兵值必须是非空字符串：空字符串会被 el-select 当成未选择而显示占位文字，用户看不出当前是"不用登录"。
 * 凡是按"当前选了什么账户"分支的地方都用这里的判断，不要在模板里写 !id 或与哨兵值直接比较。
 */
export const NO_LOGIN_ACCOUNT = '__NONE__'
export const NEW_LOGIN_ACCOUNT = '__NEW__'

/** 不用登录：哨兵值或空值（项目刚切换、尚未加载账户列表时） */
export function isNoLoginAccount(id: string | null | undefined): boolean {
  return !id || id === NO_LOGIN_ACCOUNT
}

export function isNewLoginAccount(id: string | null | undefined): boolean {
  return id === NEW_LOGIN_ACCOUNT
}

/** 已保存的真实账户 */
export function isSavedAccount(id: string | null | undefined): boolean {
  return !!id && id !== NO_LOGIN_ACCOUNT && id !== NEW_LOGIN_ACCOUNT
}

/** 不用登录时用例自己要填目标网址；选了账户（含新建）时以登录网址为入口 */
export function needsTargetUrl(id: string | null | undefined): boolean {
  return isNoLoginAccount(id)
}
