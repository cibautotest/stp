/**
 * auth.js — 插件认证模块（测试用例可视化插件 v1.92）
 * 提供登录、项目列表、创建项目等平台 API 调用
 *
 * 对接接口：
 *   POST /api/platform/auth/login          登录（响应体含 token + user）
 *   GET  /api/platform/auth/me             当前用户（Bearer）
 *   GET  /api/platform/projects?size=100    项目列表（分页上限 100，读 items 字段）
 *   POST /api/platform/projects            创建项目（重名时返回已有项目并授权）
 */

(function () {
  'use strict';

  // ─── Platform URL ──────────────────────────────────────────
  var DEFAULT_PLATFORM_URL = 'http://10.3.71.229:8081';

  function getPlatformUrl() {
    try {
      return localStorage.getItem('midscene_platform_url') || DEFAULT_PLATFORM_URL;
    } catch (e) { return DEFAULT_PLATFORM_URL; }
  }

  function setPlatformUrl(url) {
    try { localStorage.setItem('midscene_platform_url', url); } catch (e) {}
  }

  // ─── Login ─────────────────────────────────────────────────
  /**
   * @param {string} username
   * @param {string} password
   * @returns {Promise<{success: boolean, token?: string, user?: object, error?: string}>}
   */
  async function login(username, password) {
    var platformUrl = getPlatformUrl();
    // 12 秒超时：地址填错（如填成不通的 IP）时不让用户无限等待
    var controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    var timer = controller ? setTimeout(function () { controller.abort(); }, 12000) : null;
    try {
      var resp = await fetch(platformUrl + '/api/platform/auth/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: username, password: password }),
        signal: controller ? controller.signal : undefined
      });

      // 只有 JSON 响应才当作平台返回，避免把网页/网关错误页解析成"密码错误"
      var contentType = (resp.headers.get('Content-Type') || '').toLowerCase();
      var data = contentType.indexOf('json') >= 0
        ? await resp.json().catch(function () { return null; })
        : null;

      if (resp.status === 401) {
        return {
          success: false, status: 401, platformUrl: platformUrl,
          error: '账号或密码错误。请确认该账号已在 ' + platformUrl + ' 注册'
        };
      }

      // 403 通常不是账号问题：地址落在了非平台服务（如本机 80/网关端口）被拒绝
      if (resp.status === 403) {
        return {
          success: false, status: 403, platformUrl: platformUrl,
          error: '平台拒绝访问（HTTP 403）：' + platformUrl + ' 可能不是 STP 平台服务，请检查端口（平台服务默认 8081，如 http://localhost:8081）'
        };
      }

      if (!resp.ok) {
        var serverMsg = data && (data.error || data.message);
        return {
          success: false, status: resp.status, platformUrl: platformUrl,
          error: serverMsg || ('平台响应异常（HTTP ' + resp.status + '），请确认平台地址 ' + platformUrl + ' 是否正确')
        };
      }

      if (!data || !data.token) {
        return {
          success: false, status: resp.status, platformUrl: platformUrl,
          error: '登录响应缺少 token，请确认 ' + platformUrl + ' 是否为 STP 平台服务'
        };
      }

      return { success: true, token: data.token, user: data.user, platformUrl: platformUrl };
    } catch (e) {
      if (e && e.name === 'AbortError') {
        return {
          success: false, platformUrl: platformUrl,
          error: '网络错误：连接超时（12 秒），请确认平台地址 ' + platformUrl + ' 可访问'
        };
      }
      return {
        success: false, platformUrl: platformUrl,
        error: '网络错误：无法连接 ' + platformUrl + '，请检查地址或平台是否已启动'
      };
    } finally {
      if (timer) clearTimeout(timer);
    }
  }

  // ─── Get project list ──────────────────────────────────────
  /**
   * @param {string} token
   * @returns {Promise<{success: boolean, projects?: Array, error?: string}>}
   */
  async function getProjects(token) {
    var platformUrl = getPlatformUrl();
    try {
      // 后端分页 size 上限为 100（@Max(100) 校验）
      var resp = await fetch(platformUrl + '/api/platform/projects?size=100', {
        headers: { 'Authorization': 'Bearer ' + token }
      });

      if (!resp.ok) {
        return { success: false, error: '获取项目列表失败' };
      }

      var data = await resp.json();
      var projects = data.items || data.records || data || [];
      if (!Array.isArray(projects)) projects = [];
      return { success: true, projects: projects };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Create project ────────────────────────────────────────
  /**
   * @param {string} token
   * @param {string} name
   * @returns {Promise<{success: boolean, project?: object, error?: string}>}
   */
  async function createProject(token, name) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/projects', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Authorization': 'Bearer ' + token
        },
        body: JSON.stringify({ name: name })
      });

      if (resp.ok || resp.status === 200) {
        // 200: project already exists, 201: created
        var project = await resp.json();
        return { success: true, project: project };
      }

      var errData = await resp.json().catch(function () { return {}; });
      return { success: false, error: errData.error || '创建项目失败' };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Get case directories of a project ─────────────────────
  /**
   * @param {string} token
   * @param {string} projectId
   * @returns {Promise<{success: boolean, directories?: Array, error?: string}>}
   */
  async function getDirectories(token, projectId) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/case-directories?projectId=' + encodeURIComponent(projectId), {
        headers: { 'Authorization': 'Bearer ' + token }
      });

      if (!resp.ok) {
        return { success: false, error: '获取目录列表失败' };
      }

      var data = await resp.json();
      var directories = Array.isArray(data) ? data : (data.items || data.records || []);
      if (!Array.isArray(directories)) directories = [];
      return { success: true, directories: directories };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Create case directory ─────────────────────────────────
  /**
   * @param {string} token
   * @param {string} projectId
   * @param {string} name
   * @returns {Promise<{success: boolean, directory?: object, error?: string}>}
   */
  async function createDirectory(token, projectId, name) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/case-directories', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Authorization': 'Bearer ' + token
        },
        body: JSON.stringify({ projectId: projectId, name: name })
      });

      if (resp.ok) {
        var directory = await resp.json();
        return { success: true, directory: directory };
      }

      var errData = await resp.json().catch(function () { return {}; });
      return { success: false, error: errData.error || '创建目录失败' };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Get login methods of a project ────────────────────────
  async function getLoginMethods(token, projectId) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/login-methods?projectId=' + encodeURIComponent(projectId), {
        headers: { 'Authorization': 'Bearer ' + token }
      });
      if (!resp.ok) return { success: false, error: '获取登录方式列表失败' };
      var data = await resp.json();
      return { success: true, methods: Array.isArray(data) ? data : [] };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Create login method ───────────────────────────────────
  async function createLoginMethod(token, payload) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/login-methods', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + token },
        body: JSON.stringify(payload)
      });
      if (resp.ok) {
        return { success: true, method: await resp.json() };
      }
      var errData = await resp.json().catch(function () { return {}; });
      return { success: false, error: errData.error || '创建登录方式失败' };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Get environments of a project ────────────────────────
  /**
   * @param {string} token
   * @param {string} projectId
   * @returns {Promise<{success: boolean, environments?: Array, error?: string}>}
   */
  async function getEnvironments(token, projectId) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/environments?projectId=' + encodeURIComponent(projectId), {
        headers: { 'Authorization': 'Bearer ' + token }
      });
      if (!resp.ok) return { success: false, error: '获取执行环境列表失败' };
      var data = await resp.json();
      return { success: true, environments: Array.isArray(data) ? data : [] };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Create environment ────────────────────────────────────
  /**
   * @param {string} token
   * @param {{projectId: string, name: string, baseUrl: string, defaultLoginMethodId?: string}} payload
   * @returns {Promise<{success: boolean, environment?: object, error?: string}>}
   */
  async function createEnvironment(token, payload) {
    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/environments', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + token },
        body: JSON.stringify(payload)
      });
      if (resp.ok) {
        return { success: true, environment: await resp.json() };
      }
      var errData = await resp.json().catch(function () { return {}; });
      return { success: false, error: errData.error || '创建执行环境失败' };
    } catch (e) {
      return { success: false, error: '网络错误，请检查平台是否已启动' };
    }
  }

  // ─── Expose to global scope ────────────────────────────────
  window.MidsceneAuth = {
    login: login,
    getProjects: getProjects,
    createProject: createProject,
    getDirectories: getDirectories,
    createDirectory: createDirectory,
    getLoginMethods: getLoginMethods,
    createLoginMethod: createLoginMethod,
    getEnvironments: getEnvironments,
    createEnvironment: createEnvironment,
    getPlatformUrl: getPlatformUrl
  };
})();
