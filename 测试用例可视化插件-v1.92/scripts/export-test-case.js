/**
 * export-test-case.js — 用例导出模块（测试用例可视化插件 v1.92）
 *
 * 核心流程（三阶段状态机）：
 *   UNAUTHENTICATED（登录遮罩）→ PROJECT_SELECT（项目选择/创建）→ READY（就绪）
 *
 * 步骤日志系统（关键）：
 *   官方 Playground 单轮清除对话历史（DOM 中永远只有最新一条指令），
 *   因此导出步骤不再依赖 DOM，而是插件自维护持久化日志：
 *   - 新指令出现 → 记录 { text, status: 'running' }（按页面 URL 分组，localStorage）
 *   - antd 通知含 "Execution failed" → 最新 running 标 failure
 *   - 新指令到来 / 文本稳定 3s → 关键词判定上一轮的 success/failure
 *
 * 导出默认勾选规则：
 *   - failure：红色 ✗，默认不选
 *   - 已生成过用例：黄色徽章"已生成: 用例名"，默认不选（按项目维度记录）
 *   - running（未确认）：蓝色 ⏳，默认选
 *   - 其余：默认选
 *
 * 项目目录（平台层级：项目-目录-用例）：
 *   导出弹窗必选目录，数据与平台同步，支持创建目录，按项目记忆上次选择。
 *
 * 一键同步平台（一步式接口）：
 *   POST /api/platform/execute/create-and-execute  Body: { projectId, directoryId, name, nlp }
 *
 * 随机数按钮：
 *   指定位数生成随机数 → 自动插入聊天输入框（触发 React input 事件）
 */
(function () {
  'use strict';

  // ─── State machine ─────────────────────────────────────────
  var STATE = {
    UNAUTHENTICATED: 'unauthenticated',
    PROJECT_SELECT:  'project_select',
    READY:           'ready'
  };
  var _state = STATE.UNAUTHENTICATED;
  var _authToken = null;
  var _currentUser = null;
  var _loginBusy = false; // 登录请求进行中（防重入 + 控制按钮 loading 态）

  // ═══════════════════════════════════════════════════════════
  //  步骤日志系统（按项目维度分组持久化）
  //  结构: { "<projectId>": [ { text, status: 'running'|'success'|'failure', ts } ] }
  // ═══════════════════════════════════════════════════════════
  var STEP_LOG_KEY = 'midscene_step_log';

  function normalizeStepText(t) {
    return (t || '').replace(/\s+/g, ' ').trim();
  }

  // 去冒号前缀后规范化（与已生成指纹的文本格式对齐）
  function normalizeForCompare(t) {
    var raw = (t || '').trim();
    var colonIndex = raw.indexOf(':');
    if (colonIndex >= 0) raw = raw.substring(colonIndex + 1).trim();
    return raw.replace(/\s+/g, ' ').trim();
  }

  function readStepLogAll() {
    try { return JSON.parse(localStorage.getItem(STEP_LOG_KEY) || '{}'); } catch (e) { return {}; }
  }

  function writeStepLogAll(all) {
    try { localStorage.setItem(STEP_LOG_KEY, JSON.stringify(all)); } catch (e) {}
  }

  function getStepLog(projectId) {
    if (!projectId) return [];
    var all = readStepLogAll();
    return all[projectId] || [];
  }

  function appendStepLog(projectId, entry) {
    if (!projectId) return;
    var all = readStepLogAll();
    var list = all[projectId] || [];
    list.push(entry);
    all[projectId] = list;
    writeStepLogAll(all);
  }

  function updateLatestRunningStatus(projectId, status) {
    if (!projectId) return;
    var all = readStepLogAll();
    var list = all[projectId] || [];
    for (var i = list.length - 1; i >= 0; i--) {
      if (list[i].status === 'running') {
        list[i].status = status;
        writeStepLogAll(all);
        return;
      }
    }
    // 无 running 记录：若为 failure，回改最近一条误判的 success（执行中的稳定窗口可能被提前判成功，
    // 之后才出现 Task failed —— 失败信号必须能覆盖提前的成功判定）
    if (status === 'failure') {
      for (var j = list.length - 1; j >= 0; j--) {
        if (list[j].status === 'success') {
          list[j].status = 'failure';
          writeStepLogAll(all);
          console.log('[STP-DIAG] 回改：最近一条 success 已修正为 failure（Task failed 出现晚于稳定判定）');
          return;
        }
        if (list[j].status === 'failure') return; // 最近一条已是失败（同一失败已处理）
      }
    }
  }

  // ─── 当前页面 URL 跟踪 ─────────────────────────────────────
  var _currentPageUrl = '';

  function refreshPageUrl(callback) {
    try {
      chrome.tabs.query({ active: true, currentWindow: true }, function (tabs) {
        if (chrome.runtime && chrome.runtime.lastError) {
          console.log('[STP-DIAG] refreshPageUrl lastError:', chrome.runtime.lastError.message);
        }
        var url = (tabs && tabs[0] && tabs[0].url && tabs[0].url.indexOf('chrome://') !== 0)
            ? tabs[0].url : '';
        _currentPageUrl = url;
        console.log('[STP-DIAG] refreshPageUrl ->', JSON.stringify(url), 'tabs:', tabs ? tabs.length : 'null');
        if (callback) callback(url);
      });
    } catch (e) {
      console.log('[STP-DIAG] refreshPageUrl EXCEPTION:', e.message);
      if (callback) callback(_currentPageUrl);
    }
  }

  // ─── 已生成步骤指纹（按项目维度） ─────────────────────────
  // 存储结构: { "<projectId>": [ { text: "<规范化文本>", cases: [{ name, id, ts }] } ] }
  var EXPORTED_KEY = 'midscene_exported_steps';

  function getExportedSteps(projectId) {
    try {
      var all = JSON.parse(localStorage.getItem(EXPORTED_KEY) || '{}');
      return all[projectId] || [];
    } catch (e) { return []; }
  }

  function recordExportedSteps(projectId, stepTexts, caseName, caseId) {
    if (!projectId || !stepTexts || stepTexts.length === 0) return;
    try {
      var all = JSON.parse(localStorage.getItem(EXPORTED_KEY) || '{}');
      var list = all[projectId] || [];
      stepTexts.forEach(function (s) {
        var norm = normalizeForCompare(s);
        var hit = list.find(function (e) { return e.text === norm; });
        if (hit) {
          hit.cases.push({ name: caseName, id: caseId, ts: Date.now() });
        } else {
          list.push({ text: norm, cases: [{ name: caseName, id: caseId, ts: Date.now() }] });
        }
      });
      all[projectId] = list;
      localStorage.setItem(EXPORTED_KEY, JSON.stringify(all));
    } catch (e) {}
  }

  function getCurrentProjectId() {
    try { return localStorage.getItem('midscene_project_id') || ''; } catch (e) { return ''; }
  }

  // ═══════════════════════════════════════════════════════════
  //  页面数据（录制时收集当前页面的表单数据）
  //  存储: midscene_page_data = { "<projectId>": [ { id, namespace, url, fields: [{ name, type, value, varName }], ts } ] }
  //  每条数据对应步骤日志里的一条「批量填写：…」步骤（pageDataId 关联），取值用 ${分组.变量名} 引用；
  //  导出时数据随 create-and-execute 的 midsceneJson 写入执行环境，步骤执行时按环境取值。
  // ═══════════════════════════════════════════════════════════
  var PAGE_DATA_KEY = 'midscene_page_data';
  var PD_TYPES = [
    { type: 'input', label: '输入框' },
    { type: 'select', label: '下拉框' },
    { type: 'radio', label: '单选' },
    { type: 'check', label: '勾选' },
    { type: 'uncheck', label: '取消勾选' }
  ];
  var PD_WORD = { input: '输入', select: '选择', radio: '单选', check: '勾选', uncheck: '取消勾选' };
  var _pdEditId = null;

  function readPageDataAll() {
    try { return JSON.parse(localStorage.getItem(PAGE_DATA_KEY) || '{}'); } catch (e) { return {}; }
  }

  function getPageDataList(projectId) {
    if (!projectId) return [];
    return readPageDataAll()[projectId] || [];
  }

  function writePageDataList(projectId, list) {
    if (!projectId) return;
    var all = readPageDataAll();
    all[projectId] = list;
    try { localStorage.setItem(PAGE_DATA_KEY, JSON.stringify(all)); } catch (e) {}
  }

  /** 变量名 / 分组名：去掉路径语法与模板字符串里的特殊字符，空白和连续下划线合并 */
  function pdKey(raw, fallback) {
    var k = String(raw || '').replace(/[.\[\]()"'`\\${}\s]/g, '_').replace(/_+/g, '_').replace(/^_+|_+$/g, '');
    if (!k) k = fallback;
    if (/^[0-9]/.test(k)) k = 'f_' + k;
    return k.slice(0, 100);
  }

  /** 分组名默认取网址路径（稳定，不依赖页面标题）；取不到时用 page */
  function pdNamespaceFromUrl(url) {
    try {
      var path = new URL(url).pathname;
      var ns = path.split('/').filter(Boolean).join('_').replace(/[^\w\u4e00-\u9fa5]/g, '_');
      ns = pdKey(ns, '');
      return ns ? ns.slice(0, 60) : 'page';
    } catch (e) {
      return 'page';
    }
  }

  function pdUniqueVarName(base, used) {
    var name = base;
    var n = 2;
    while (used[name]) { name = base + '_' + n; n++; }
    used[name] = true;
    return name;
  }

  /**
   * 在页面内执行：读取当前页面已填写的表单控件。
   * 会被 chrome.scripting 序列化后在页面里运行，不能引用闭包里的任何变量。
   */
  function collectPageFieldsInPage() {
    var doc = document;
    var out = [];
    var seen = {};
    var radioSeen = {};
    var show = function (s) {
      return String(s == null ? '' : s).replace(/\s+/g, ' ').replace(/[*＊:：]\s*$/, '')
        .replace(/[（(]\s*必填\s*[)）]/g, '').trim();
    };
    var visible = function (el) {
      var r = el.getBoundingClientRect();
      var st = doc.defaultView.getComputedStyle(el);
      return r.width >= 1 && r.height >= 1 && st.visibility !== 'hidden' && st.display !== 'none';
    };
    var itemLabel = function (el) {
      var item = el.closest('fieldset, tr, .el-form-item, .ant-form-item, .arco-form-item, .van-cell, .form-group, .form-item, .field, li, dd');
      if (item) {
        var lab = item.querySelector('th, dt, legend, .el-form-item__label, .ant-form-item-label, .arco-form-item-label, .van-field__label, .label');
        if (lab) return show(lab.textContent);
      }
      return '';
    };
    var nameOf = function (el) {
      var n = show(el.getAttribute('aria-label')) || show(el.getAttribute('placeholder')) || itemLabel(el);
      if (!n && el.id) {
        var l = doc.querySelector('label[for="' + el.id + '"]');
        if (l) n = show(l.textContent);
      }
      if (!n) {
        var wrap = el.closest('label');
        if (wrap) n = show(wrap.textContent);
      }
      return n || show(el.getAttribute('name')) || '';
    };
    var push = function (f) {
      if (!f.name) return;
      var k = f.name + '|' + f.type + '|' + f.value;
      if (seen[k]) return;
      seen[k] = 1;
      out.push(f);
    };
    var skipType = /^(hidden|file|submit|button|reset|image|range|color|search)$/i;
    var els = doc.querySelectorAll('input, textarea, select, [role="switch"]');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      var tag = el.tagName;
      var type = (el.getAttribute('type') || '').toLowerCase();
      var isSwitch = el.getAttribute('role') === 'switch' && tag !== 'INPUT';
      if (el.disabled || el.getAttribute('aria-disabled') === 'true' || !visible(el)) continue;
      if (tag === 'SELECT') {
        var opt = el.selectedOptions && el.selectedOptions[0];
        push({ name: nameOf(el), type: 'select', value: opt ? opt.textContent.trim() : '' });
      } else if (type === 'checkbox' || isSwitch) {
        if (el.checked || el.getAttribute('aria-checked') === 'true') push({ name: nameOf(el), type: 'check', value: '' });
      } else if (type === 'radio') {
        if (!el.checked) continue;
        var gname = itemLabel(el) || show(el.getAttribute('name')) || nameOf(el);
        if (radioSeen[gname]) continue;
        radioSeen[gname] = 1;
        var wrapLabel = el.closest('label');
        var own = show(el.getAttribute('aria-label')) || (wrapLabel ? show(wrapLabel.textContent) : '') || show(el.value);
        push({ name: gname, type: 'radio', value: own });
      } else if (isSwitch) {
        continue;
      } else if (tag === 'TEXTAREA' || !skipType.test(type)) {
        if (!el.value) continue;
        push({ name: nameOf(el), type: 'input', value: el.value });
      }
    }
    return out;
  }

  /** 读取当前标签页的表单；callback({ ok, fields, url, error }) */
  function readCurrentPageFields(callback) {
    try {
      chrome.tabs.query({ active: true, currentWindow: true }, function (tabs) {
        var tab = tabs && tabs[0];
        if (!tab || !tab.id || !/^https?:/i.test(tab.url || '')) {
          callback({ ok: false, error: '当前标签页不是可以读取的网页' });
          return;
        }
        chrome.scripting.executeScript({ target: { tabId: tab.id }, func: collectPageFieldsInPage }, function (results) {
          if (chrome.runtime && chrome.runtime.lastError) {
            callback({ ok: false, error: chrome.runtime.lastError.message });
            return;
          }
          var fields = results && results[0] ? results[0].result : [];
          callback({ ok: true, fields: fields || [], url: tab.url });
        });
      });
    } catch (e) {
      callback({ ok: false, error: e.message || '读取页面失败' });
    }
  }

  function pdEl(id) { return document.getElementById(id); }

  function pdSetError(msg) {
    var el = pdEl('midscene-pd-error');
    if (el) { el.textContent = msg || ''; el.classList.remove('ok'); }
  }

  function pdNotice(msg) {
    var el = pdEl('midscene-pd-error');
    if (el) { el.textContent = msg || ''; el.classList.add('ok'); }
  }

  function addPageDataRow(field) {
    field = field || { name: '', type: 'input', value: '', varName: '' };
    var tbody = pdEl('midscene-pd-rows');
    if (!tbody) return;
    var tr = document.createElement('tr');

    var tdName = document.createElement('td');
    var nameInput = document.createElement('input');
    nameInput.type = 'text';
    nameInput.className = 'pd-name';
    nameInput.placeholder = '如 客户名称';
    nameInput.maxLength = 60;
    nameInput.value = field.name || '';
    nameInput.addEventListener('input', function () {
      if (!nameInput.dataset.varTouched) {
        var varInput = tr.querySelector('.pd-var');
        if (varInput && !varInput.dataset.varTouched) varInput.value = pdKey(nameInput.value, '');
      }
      updatePageDataJson();
    });
    tdName.appendChild(nameInput);

    var tdType = document.createElement('td');
    var typeSelect = document.createElement('select');
    typeSelect.className = 'pd-type';
    PD_TYPES.forEach(function (t) {
      var opt = document.createElement('option');
      opt.value = t.type;
      opt.textContent = t.label;
      typeSelect.appendChild(opt);
    });
    typeSelect.value = PD_WORD[field.type] ? field.type : 'input';
    typeSelect.addEventListener('change', updatePageDataJson);
    tdType.appendChild(typeSelect);

    var tdValue = document.createElement('td');
    var valueInput = document.createElement('input');
    valueInput.type = 'text';
    valueInput.className = 'pd-value';
    valueInput.placeholder = '要填写的值';
    valueInput.maxLength = 1000;
    valueInput.value = field.value || '';
    valueInput.addEventListener('input', updatePageDataJson);
    tdValue.appendChild(valueInput);

    var tdVar = document.createElement('td');
    var varInput = document.createElement('input');
    varInput.type = 'text';
    varInput.className = 'pd-var';
    varInput.placeholder = '变量名';
    varInput.maxLength = 100;
    varInput.value = field.varName || pdKey(field.name, '');
    varInput.addEventListener('input', function () { varInput.dataset.varTouched = '1'; updatePageDataJson(); });
    tdVar.appendChild(varInput);

    var tdDel = document.createElement('td');
    var delBtn = document.createElement('button');
    delBtn.type = 'button';
    delBtn.className = 'pd-del';
    delBtn.textContent = '删除';
    delBtn.addEventListener('click', function () {
      tr.parentNode.removeChild(tr);
      updatePageDataJson();
    });
    tdDel.appendChild(delBtn);

    tr.appendChild(tdName);
    tr.appendChild(tdType);
    tr.appendChild(tdValue);
    tr.appendChild(tdVar);
    tr.appendChild(tdDel);
    tbody.appendChild(tr);
    updatePageDataJson();
  }

  function pdNamespace() {
    var el = pdEl('midscene-pd-namespace');
    return el ? el.value.trim() : '';
  }

  function readPageDataRows() {
    var rows = [];
    var trs = document.querySelectorAll('#midscene-pd-rows tr');
    trs.forEach(function (tr) {
      var type = tr.querySelector('.pd-type');
      rows.push({
        name: tr.querySelector('.pd-name').value.trim(),
        type: type ? type.value : 'input',
        value: tr.querySelector('.pd-value').value.trim(),
        varName: tr.querySelector('.pd-var').value.trim()
      });
    });
    return rows;
  }

  /** 一条页面数据 → { 分组: { 变量名: 取值 } } */
  function pageDataJsonOf(namespace, fields) {
    var json = {};
    var group = {};
    json[namespace] = group;
    fields.forEach(function (f) { group[f.varName] = f.value; });
    return json;
  }

  function updatePageDataJson() {
    var jsonEl = pdEl('midscene-pd-json');
    var emptyEl = pdEl('midscene-pd-empty');
    var rows = readPageDataRows();
    if (emptyEl) emptyEl.style.display = rows.length ? 'none' : '';
    if (!jsonEl || jsonEl.dataset.editing === '1') return;
    var ns = pdNamespace() || 'page';
    jsonEl.value = JSON.stringify(pageDataJsonOf(ns, rows.filter(function (r) { return r.varName; })), null, 2);
  }

  /**
   * 把 JSON 预览框里改过的内容写回字段表；分组名以 JSON 的键为准。
   * 返回是否应用成功（JSON 有误时在弹窗里提示并返回 false）；成功后预览框恢复跟随字段表实时更新
   */
  function applyPageDataJson() {
    var jsonEl = pdEl('midscene-pd-json');
    var parsed;
    try { parsed = JSON.parse(jsonEl.value); } catch (e) { pdSetError('JSON 格式有误：' + e.message); return false; }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) { pdSetError('JSON 必须是一个对象，形如 {"customer_page": {"name": "张三"}}'); return false; }
    var keys = Object.keys(parsed);
    if (keys.length !== 1) { pdSetError('JSON 里只能有一个分组（最外层只有一个键）'); return false; }
    var group = parsed[keys[0]];
    if (!group || typeof group !== 'object' || Array.isArray(group)) { pdSetError('分组下的内容必须是对象'); return false; }
    jsonEl.dataset.editing = '';
    var existing = {};
    readPageDataRows().forEach(function (r) { existing[r.varName] = r; });
    var tbody = pdEl('midscene-pd-rows');
    tbody.innerHTML = '';
    Object.keys(group).forEach(function (key) {
      var old = existing[key];
      addPageDataRow({ name: old ? old.name : key, type: old ? old.type : 'input', value: String(group[key] == null ? '' : group[key]), varName: key });
    });
    var nsEl = pdEl('midscene-pd-namespace');
    if (nsEl) nsEl.value = keys[0];
    updatePageDataJson();
    pdSetError('');
    return true;
  }

  function closePageDataDialog() {
    var overlay = pdEl('midscene-page-data-overlay');
    if (overlay) overlay.classList.remove('active');
  }

  /** 打开填写弹窗；entryId 有值时重新编辑已保存的那条 */
  function openPageDataDialog(entryId) {
    if (_state !== STATE.READY) { showAuthOverlay(); return; }
    var tbody = pdEl('midscene-pd-rows');
    var jsonEl = pdEl('midscene-pd-json');
    var nsEl = pdEl('midscene-pd-namespace');
    tbody.innerHTML = '';
    jsonEl.value = '';
    jsonEl.dataset.editing = '';
    pdSetError('');
    var projectId = getCurrentProjectId();
    var entry = entryId ? getPageDataList(projectId).find(function (e) { return e.id === entryId; }) : null;
    _pdEditId = entry ? entry.id : null;
    if (nsEl) nsEl.value = entry ? entry.namespace : '';
    if (entry) {
      entry.fields.forEach(function (f) { addPageDataRow(f); });
    }
    var overlay = pdEl('midscene-page-data-overlay');
    if (overlay) overlay.classList.add('active');
    updatePageDataJson();
    if (!entry) {
      // 新填写：读取当前页面的表单；分组名按当前页面地址带出
      nsEl.value = pdNamespaceFromUrl(_currentPageUrl);
      updatePageDataJson();
      readCurrentPageFields(function (res) {
        if (!res.ok) {
          pdSetError(res.error || '读取页面表单失败，可手动添加字段');
          return;
        }
        if (res.url) { nsEl.value = pdNamespaceFromUrl(res.url); }
        var used = {};
        res.fields.forEach(function (f) {
          addPageDataRow({ name: f.name, type: f.type, value: f.value, varName: pdUniqueVarName(pdKey(f.name, 'field'), used) });
        });
        if (!res.fields.length) pdSetError('当前页面没有读取到已填写的表单字段，可手动添加');
      });
    }
  }

  /** 页面数据 → 批量填写步骤；取值不写死，用 ${分组.变量名} 引用执行环境里的变量 */
  function pageDataStepText(namespace, fields) {
    var parts = fields.map(function (f) {
      var text = PD_WORD[f.type] + '[' + f.name + ']';
      var needsValue = f.type === 'input' || f.type === 'select' || f.type === 'radio';
      return needsValue ? text + '=${' + namespace + '.' + f.varName + '}' : text;
    });
    return '批量填写：' + parts.join('；');
  }

  function savePageDataEntry() {
    // JSON 预览框里改过内容时先应用回字段表（JSON 有误则停在弹窗里提示），再按字段表保存
    var jsonEl = pdEl('midscene-pd-json');
    if (jsonEl && jsonEl.dataset.editing === '1' && !applyPageDataJson()) return;
    var ns = pdNamespace();
    if (!ns) { pdSetError('请填写数据分组'); return; }
    if (/[.\[\]()"'`\\${}\s]/.test(ns)) { pdSetError('数据分组不能包含 . [ ] ( ) 引号、空格或 $ { }'); return; }
    var fields = readPageDataRows();
    if (!fields.length) { pdSetError('请至少保留一个字段'); return; }
    var used = {};
    for (var i = 0; i < fields.length; i++) {
      var f = fields[i];
      var row = '第 ' + (i + 1) + ' 行';
      if (!f.name) { pdSetError(row + '：请填写字段名'); return; }
      if (!f.varName) { f.varName = pdKey(f.name, 'field_' + (i + 1)); }
      if (/[.\[\]()"'`\\${}\s]/.test(f.varName)) { pdSetError(row + '：变量名不能包含 . [ ] ( ) 引号、空格或 $ { }'); return; }
      if (used[f.varName]) { pdSetError(row + '：变量名「' + f.varName + '」与其它字段重复'); return; }
      used[f.varName] = true;
      if ((f.type === 'input' || f.type === 'select' || f.type === 'radio') && !f.value) {
        pdSetError(row + '：请填写「' + f.name + '」的取值');
        return;
      }
    }
    var projectId = getCurrentProjectId();
    if (!projectId) { pdSetError('请先选择项目'); return; }
    var list = getPageDataList(projectId);
    var entry = _pdEditId ? list.find(function (e) { return e.id === _pdEditId; }) : null;
    var isNew = !entry;
    if (isNew) {
      entry = { id: 'pd_' + Date.now() + '_' + Math.floor(Math.random() * 1000), url: _currentPageUrl };
      list.push(entry);
    }
    entry.namespace = ns;
    entry.fields = fields;
    entry.ts = Date.now();
    writePageDataList(projectId, list);
    syncPageDataStep(projectId, entry);
    renderPageDataList(exportTargetProjectId());
    // 先在弹窗里提示保存结果，稍后自动关闭（导出弹窗未打开时也能看到）
    pdNotice(isNew ? '已保存为填写步骤：' + ns + '（' + fields.length + ' 个字段）' : '已更新填写步骤：' + ns);
    setTimeout(closePageDataDialog, 1200);
  }

  /** 让步骤日志里与这条页面数据对应的「批量填写」步骤保持同步 */
  function syncPageDataStep(projectId, entry, remove) {
    var all = readStepLogAll();
    var list = all[projectId] || [];
    var kept = [];
    var updated = false;
    list.forEach(function (e) {
      if (e.pageDataId !== entry.id) { kept.push(e); return; }
      if (remove) return;
      e.text = pageDataStepText(entry.namespace, entry.fields);
      e.status = 'success';
      updated = true;
      kept.push(e);
    });
    if (!remove && !updated) {
      kept.push({ text: pageDataStepText(entry.namespace, entry.fields), status: 'success', ts: Date.now(), pageDataId: entry.id });
    }
    all[projectId] = kept;
    writeStepLogAll(all);
    if (document.getElementById('midscene-modal-overlay').classList.contains('active')) renderStepsFromLog();
  }

  function deletePageDataEntry(id) {
    var projectId = exportTargetProjectId();
    var list = getPageDataList(projectId);
    var entry = list.find(function (e) { return e.id === id; });
    if (!entry) return;
    writePageDataList(projectId, list.filter(function (e) { return e.id !== id; }));
    syncPageDataStep(projectId, entry, true);
    renderPageDataList(projectId);
  }

  /** 导出弹窗当前选中的项目（新建项目时为空） */
  function exportTargetProjectId() {
    var selectEl = document.getElementById('midscene-project-select');
    var v = selectEl ? selectEl.value : '';
    return v && v !== '__CREATE_NEW__' ? v : getCurrentProjectId();
  }

  function renderPageDataList(projectId) {
    var listEl = pdEl('midscene-page-data-list');
    var section = pdEl('midscene-page-data-section');
    if (!listEl || !section) return;
    var list = getPageDataList(projectId);
    listEl.innerHTML = '';
    section.style.display = list.length ? 'block' : 'none';
    list.forEach(function (entry) {
      var item = document.createElement('div');
      item.className = 'midscene-pd-item';
      var text = document.createElement('span');
      text.className = 'pd-item-text';
      text.textContent = entry.namespace + '：' + entry.fields.length + ' 个字段（' + entry.fields.map(function (f) { return f.name; }).join('、') + '）';
      text.title = text.textContent;
      var editBtn = document.createElement('button');
      editBtn.type = 'button';
      editBtn.textContent = '编辑';
      editBtn.addEventListener('click', function () { openPageDataDialog(entry.id); });
      var delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'pd-del';
      delBtn.textContent = '删除';
      delBtn.addEventListener('click', function () { deletePageDataEntry(entry.id); });
      item.appendChild(text);
      item.appendChild(editBtn);
      item.appendChild(delBtn);
      listEl.appendChild(item);
    });
  }

  var ENV_CREATE_NEW = '__CREATE_NEW_ENV__';

  function loadEnvironmentDropdown(projectId) {
    var selectEl = pdEl('midscene-environment-select');
    if (!selectEl) return;
    selectEl.innerHTML = '<option value="">— 不使用执行环境 —</option>';
    if (!projectId || !_authToken) { syncEnvironmentVisibility(); return; }
    var newOpt = document.createElement('option');
    newOpt.value = ENV_CREATE_NEW;
    newOpt.textContent = '新建执行环境…';
    selectEl.appendChild(newOpt);
    var remembered = '';
    try {
      var saved = JSON.parse(localStorage.getItem('midscene_export_env') || '{}');
      remembered = saved[projectId] || '';
    } catch (e) {}
    MidsceneAuth.getEnvironments(_authToken, projectId).then(function (res) {
      if (!selectEl.isConnected) return;
      var envs = res && res.success ? res.environments || [] : [];
      envs.forEach(function (env) {
        var opt = document.createElement('option');
        opt.value = env.id;
        opt.textContent = env.name + (env.baseUrl ? '（' + env.baseUrl + '）' : '');
        selectEl.insertBefore(opt, selectEl.lastChild);
      });
      selectEl.value = remembered;
      syncEnvironmentVisibility();
    });
    syncEnvironmentVisibility();
  }

  // 选了执行环境：测试网址与登录方式由环境决定（环境地址 + 默认登录账户），这两块不再显示
  function selectedEnvironmentId() {
    var selectEl = pdEl('midscene-environment-select');
    var value = selectEl ? selectEl.value : '';
    return value === ENV_CREATE_NEW ? '' : value;
  }

  function syncEnvironmentVisibility() {
    var selectEl = pdEl('midscene-environment-select');
    var value = selectEl ? selectEl.value : '';
    var usesEnv = !!value;
    var testUrlGroup = pdEl('midscene-test-url-group');
    var loginSection = pdEl('midscene-login-section');
    var newEnvGroup = pdEl('midscene-new-environment-group');
    if (testUrlGroup) testUrlGroup.style.display = usesEnv ? 'none' : '';
    if (loginSection) loginSection.style.display = usesEnv ? 'none' : '';
    if (newEnvGroup) {
      var creating = value === ENV_CREATE_NEW;
      var wasHidden = newEnvGroup.style.display === 'none';
      newEnvGroup.style.display = creating ? 'block' : 'none';
      // 每次切换都刷新默认登录账户选项：登录方式列表可能晚于弹窗打开才加载完
      if (creating) resetNewEnvironmentForm(wasHidden);
    }
  }

  // 新建环境：地址预填测试网址的站点地址，默认登录账户列出项目的登录方式
  function resetNewEnvironmentForm(prefillUrl) {
    var urlEl = pdEl('midscene-new-environment-url');
    // 只用 http(s) 网址预填；插件页等地址不作为环境地址
    if (prefillUrl && urlEl && !urlEl.value) {
      try {
        var pageUrl = new URL(pdEl('midscene-test-url').value.trim());
        if (pageUrl.protocol === 'http:' || pageUrl.protocol === 'https:') urlEl.value = pageUrl.origin;
      } catch (e) {}
    }
    var loginEl = pdEl('midscene-new-environment-login');
    if (loginEl) {
      var selected = loginEl.value;
      loginEl.innerHTML = '<option value="">— 不登录 —</option>';
      _loginMethods.forEach(function (m) {
        var opt = document.createElement('option');
        opt.value = m.id;
        opt.textContent = (m.type === 'cas' ? 'CAS：' : '本地：') + (m.username || m.name);
        loginEl.appendChild(opt);
      });
      loginEl.value = _loginMethods.some(function (m) { return m.id === selected; }) ? selected : '';
    }
  }

  // 确保执行环境就绪（新建环境：先在平台创建，点「生成用例」时才同步；已选 → 原 id）
  async function ensureEnvironmentId(projectId) {
    var selectEl = pdEl('midscene-environment-select');
    if (!selectEl || selectEl.value !== ENV_CREATE_NEW) {
      return { ok: true, environmentId: selectEl ? selectEl.value : '' };
    }
    var name = pdEl('midscene-new-environment-name').value.trim();
    var baseUrl = pdEl('midscene-new-environment-url').value.trim();
    var loginMethodId = pdEl('midscene-new-environment-login').value;
    var created = await MidsceneAuth.createEnvironment(_authToken, {
      projectId: projectId,
      name: name,
      baseUrl: baseUrl,
      defaultLoginMethodId: loginMethodId || null
    });
    if (!created.success) return { ok: false, error: created.error || '创建执行环境失败' };
    // 重新加载下拉并选中新建的环境；新建的值不记入「上次选择」
    try {
      var saved = JSON.parse(localStorage.getItem('midscene_export_env') || '{}');
      saved[projectId] = created.environment.id;
      localStorage.setItem('midscene_export_env', JSON.stringify(saved));
    } catch (e) {}
    await loadEnvironmentDropdown(projectId);
    var fresh = pdEl('midscene-environment-select');
    if (fresh) fresh.value = created.environment.id;
    syncEnvironmentVisibility();
    return { ok: true, environmentId: created.environment.id };
  }

  function rememberEnvironment(projectId) {
    var selectEl = pdEl('midscene-environment-select');
    if (!selectEl || !projectId) return;
    try {
      var saved = JSON.parse(localStorage.getItem('midscene_export_env') || '{}');
      saved[projectId] = selectEl.value || '';
      localStorage.setItem('midscene_export_env', JSON.stringify(saved));
    } catch (e) {}
  }

  /** 勾选步骤里带页面数据的那些 → midsceneJson（{ 分组: { 变量名: 取值 } }） */
  function collectCheckedPageData(projectId) {
    var json = {};
    var entries = getPageDataList(projectId);
    var checkboxes = document.querySelectorAll('#midscene-steps-container .midscene-step-checkbox');
    var log = getStepLog(projectId);
    checkboxes.forEach(function (cb) {
      if (!cb.checked) return;
      var entry = log[Number(cb.dataset.index)];
      var data = entry && entry.pageDataId ? entries.find(function (e) { return e.id === entry.pageDataId; }) : null;
      if (!data) return;
      var group = json[data.namespace];
      if (!group) { group = {}; json[data.namespace] = group; }
      data.fields.forEach(function (f) { group[f.varName] = f.value; });
    });
    return json;
  }

  // ─── 目录选择记忆（按项目维度） ────────────────────────────
  function getRememberedDirectoryId(projectId) {
    try { return localStorage.getItem('midscene_directory_id_' + projectId) || ''; } catch (e) { return ''; }
  }

  function rememberDirectoryId(projectId, directoryId) {
    try { localStorage.setItem('midscene_directory_id_' + projectId, directoryId); } catch (e) {}
  }

  // ═══════════════════════════════════════════════════════════
  //  执行结果监听（信号 A/B/C）
  // ═══════════════════════════════════════════════════════════
  var _lastSeenBubbleText = '';
  var _settleTimer = null;

  // 收集 bubble 之后的 assistant 响应区段文本（限定 #root 内）
  function collectAssistantText(bubble) {
    var texts = [];
    var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    var pastStart = false;
    var charCount = 0;
    var node;
    while ((node = walker.nextNode())) {
      if (!pastStart) {
        if (bubble.contains(node)) pastStart = true;
        continue;
      }
      // 遇到下一个 user-message-bubble 停止
      var p = node.parentElement;
      while (p) {
        if (p !== bubble && p.classList && p.classList.contains('user-message-bubble')) {
          return texts.join('');
        }
        p = p.parentElement;
      }
      // 只统计 #root 内文本，避免弹窗干扰
      var inRoot = false;
      p = node.parentElement;
      while (p) {
        if (p.id === 'root') { inRoot = true; break; }
        p = p.parentElement;
      }
      if (!inRoot) continue;
      texts.push(node.nodeValue);
      charCount += node.nodeValue.length;
      if (charCount > 4000) break;
    }
    return texts.join('');
  }

  // 判定最新一条 running 记录
  // 核心策略：
  //   失败（强信号）：全文档扫描 "Task failed"，与指令开始时的基准快照对比——新出现的失败才归属当前步骤
  //   成功（弱信号）：响应文本连续稳定 STABLE_ROUNDS 轮（约 9s）才判成功，给晚到的失败信号留窗口
  var _lastSettleText = '';
  var _stableCount = 0;
  var _baselineFailSigs = {}; // 新指令发出时页面上已存在的失败文本指纹（旧失败不归属新步骤）
  var _handledErrBlockKeys = {}; // 已处理的对话区错误块指纹（防重复触发）
  var STABLE_ROUNDS = 1; // 没返回 Task failed 就是成功——文本一轮稳定即判成功，迟到失败由回改机制兜底

  // 对话区错误块检测：playground 执行失败时把错误渲染为 system-message 内的
  // .error-message 红字块（见 bundle CSS: .system-message-container .error-message）。
  // 仅认最后一条用户气泡之后出现的错误块（历史错误块不误伤新步骤）。
  function findNewErrorBlock() {
    var bubbles = document.querySelectorAll('.user-message-bubble');
    if (bubbles.length === 0) return null;
    var lastBubble = bubbles[bubbles.length - 1];
    var errEls = document.querySelectorAll(
      '.system-message-container .error-message, .system-message-content .error-message, [class*="system-message"] [class*="error-message"]'
    );
    for (var i = 0; i < errEls.length; i++) {
      var el = errEls[i];
      var text = (el.textContent || '').trim();
      if (!text) continue;
      // 位置必须在最后一条用户气泡之后
      if (!(lastBubble.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING)) continue;
      var key = text.slice(0, 120);
      if (_handledErrBlockKeys[key]) continue;
      return { key: key, text: text };
    }
    return null;
  }

  function snapshotFailSigs() {
    var sigs = {};
    try {
      var fullText = document.body.innerText || '';
      var re = /(?:task\s+failed|execution\s+failed)[^\n]{0,200}/gi;
      var m;
      while ((m = re.exec(fullText))) sigs[m[0].replace(/\s+/g, ' ').trim()] = 1;
    } catch (e) {}
    return sigs;
  }

  function settleLatestRunning() {
    var projectId = getCurrentProjectId();
    if (!projectId) return;
    var log = getStepLog(projectId);
    var latestRunning = null;
    for (var i = log.length - 1; i >= 0; i--) {
      if (log[i].status === 'running') { latestRunning = log[i]; break; }
    }

    // 失败判定（优先级最高）：新出现的失败指纹 → 判失败（可回改提前误判的 success）
    var currentSigs = snapshotFailSigs();
    var newFail = null;
    for (var sig in currentSigs) {
      if (!_baselineFailSigs[sig]) { newFail = sig; break; }
    }
    if (newFail) {
      console.log('[STP-DIAG] settleLatestRunning 判定: failure（新出现失败文本）:', newFail.slice(0, 80));
      updateLatestRunningStatus(projectId, 'failure');
      // 已处理的失败纳入基准，避免重复触发
      for (var s in currentSigs) _baselineFailSigs[s] = 1;
      _lastSettleText = '';
      _stableCount = 0;
      return;
    }

    if (!latestRunning) return;

    // 成功判定：响应区段连续稳定 STABLE_ROUNDS 轮才判成功
    var bubbles = document.querySelectorAll('.user-message-bubble');
    if (bubbles.length === 0) { scheduleSettle(); return; } // DOM 已清除，继续等待
    var lastBubble = bubbles[bubbles.length - 1];
    var segment = collectAssistantText(lastBubble);
    if (!segment || segment.trim().length < 10) { scheduleSettle(); return; } // 内容不足，继续等待
    if (segment !== _lastSettleText) {
      _lastSettleText = segment; // 文本仍在变化（执行中）
      _stableCount = 0;
      scheduleSettle();
      return;
    }
    _stableCount++;
    if (_stableCount < STABLE_ROUNDS) { scheduleSettle(); return; } // 稳定轮数不足，继续观察
    // 成功判定前的最后防线：对话区存在错误块 → 判失败（防"报错却被误判成功"）
    var errBlockBeforeSuccess = findNewErrorBlock();
    if (errBlockBeforeSuccess) {
      _handledErrBlockKeys[errBlockBeforeSuccess.key] = 1;
      console.log('[STP-DIAG] settleLatestRunning 判定: failure（对话区错误块）:', errBlockBeforeSuccess.text.slice(0, 80));
      updateLatestRunningStatus(projectId, 'failure');
      _lastSettleText = '';
      _stableCount = 0;
      return;
    }
    console.log('[STP-DIAG] settleLatestRunning 判定: success（无失败信号）| 前200字:', segment.slice(0, 200).replace(/\s+/g, ' '));
    updateLatestRunningStatus(projectId, 'success');
    _lastSettleText = '';
    _stableCount = 0;
    // 成功后的失败兜底窗口：Task failed 可能晚于稳定文本出现，再观察一轮（可回改）
    scheduleSettle();
  }

  function scheduleSettle() {
    if (_settleTimer) clearTimeout(_settleTimer);
    _settleTimer = setTimeout(settleLatestRunning, 3000);
  }

  // 信号 A：检测新指令出现
  function detectNewInstruction() {
    var bubbles = document.querySelectorAll('.user-message-bubble');
    if (bubbles.length === 0) return;
    var lastBubble = bubbles[bubbles.length - 1];
    var text = (lastBubble.textContent || '').trim();
    if (!text || text === _lastSeenBubbleText) return;

    console.log('[STP-DIAG] 检测到新指令:', text.slice(0, 50), '| bubbles:', bubbles.length);

    // 新指令到来：先结算上一轮 running
    if (_lastSeenBubbleText) {
      settleLatestRunning();
    }
    _lastSeenBubbleText = text;
    // 重置判定状态：基准快照（当前页面已存在的失败文本不归属新步骤）+ 稳定计数
    _baselineFailSigs = snapshotFailSigs();
    _lastSettleText = '';
    _stableCount = 0;

    // 记录新一轮 running（按当前项目维度）
    var projectId = getCurrentProjectId();
    if (!projectId) {
      console.log('[STP-DIAG] appendStepLog 跳过：未选择项目');
      return;
    }
    appendStepLog(projectId, { text: text, status: 'running', ts: Date.now() });
    console.log('[STP-DIAG] appendStepLog 已写入 projectId:', projectId);
  }

  // 信号 B：检测失败通知（antd notification / message / 任意新增文本 / 对话区错误块）
  function detectFailureNotification() {
    var projectId = getCurrentProjectId();
    if (!projectId) return;
    // B2：对话区错误块（playground 失败的主要展示位置，优先级高）
    var errBlock = findNewErrorBlock();
    if (errBlock) {
      _handledErrBlockKeys[errBlock.key] = 1;
      console.log('[STP-DIAG] 捕获对话区错误块:', errBlock.text.slice(0, 80).replace(/\s+/g, ' '));
      updateLatestRunningStatus(projectId, 'failure');
      return;
    }
    var candidates = document.querySelectorAll(
      '.ant-notification-notice, .ant-message-notice, [class*="notification"], [class*="toast"], [class*="message"], [role="alert"]'
    );
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (el.dataset && el.dataset.midsceneFailHandled === '1') continue;
      var text = el.textContent || '';
      if (text.indexOf('Execution failed') >= 0) {
        if (el.dataset) el.dataset.midsceneFailHandled = '1';
        console.log('[STP-DIAG] 捕获失败通知:', text.slice(0, 80).replace(/\s+/g, ' '));
        updateLatestRunningStatus(projectId, 'failure');
      }
    }
  }

  // 统一的 DOM 变化处理（在 MutationObserver 中调用）
  function onDomMutation() {
    detectNewInstruction();
    detectFailureNotification();
    scheduleSettle();
  }

  // ─── 标注已生成记录到步骤上 ────────────────────────────────
  // 匹配维度：弹窗当前选中的项目（用户实际要同步的目标项目），回退到当前项目
  function annotateExported(steps, projectId) {
    var pid = projectId || getCurrentProjectId();
    if (!pid || pid === '__CREATE_NEW__') return steps;
    var exported = getExportedSteps(pid);
    if (exported.length === 0) return steps;
    steps.forEach(function (s) {
      var norm = normalizeForCompare(s.text);
      var hit = exported.find(function (e) { return e.text === norm; });
      if (hit) s.exported = hit.cases;
      console.log('[STP-DIAG] annotate match:', hit ? 'HIT' : 'MISS', '| norm:', norm.slice(0, 60));
    });
    console.log('[STP-DIAG] annotateExported projectId:', pid, '指纹数:', exported.length);
    return steps;
  }

  // ─── Render the steps list into the modal ──────────────────
  function renderStepList(steps) {
    const container = document.getElementById('midscene-steps-container');
    const countEl = document.getElementById('midscene-step-count');
    if (!container) return;

    container.innerHTML = '';

    if (steps.length === 0) {
      container.innerHTML = '<div class="empty-msg" style="padding:20px 0;">当前页面还没有执行过指令，先在对话中输入并执行吧。</div>';
      if (countEl) countEl.textContent = '已选择 0 个步骤';
      return;
    }

    steps.forEach(function (step, i) {
      const item = document.createElement('div');
      item.className = 'midscene-step-item';

      const checkbox = document.createElement('input');
      checkbox.type = 'checkbox';
      checkbox.className = 'midscene-step-checkbox';
      checkbox.dataset.index = i;

      var badgeClass = 'midscene-step-status';
      var badgeIcon = '';
      var exportedBadge = null;

      if (step.exported && step.exported.length > 0) {
        // 已生成过用例：默认不勾选 + 黄色徽章
        checkbox.checked = false;
        badgeClass += ' exported';
        badgeIcon = '↺';
        item.classList.add('exported');
        var names = step.exported.map(function (c) { return c.name; });
        exportedBadge = document.createElement('span');
        exportedBadge.className = 'midscene-step-exported-badge';
        exportedBadge.textContent = '已生成: ' + names[0] + (names.length > 1 ? ' +' + (names.length - 1) : '');
        exportedBadge.title = '该步骤已生成过用例：' + names.join('、');
      } else {
        if (step.status === 'failure') {
          checkbox.checked = false;
          badgeClass += ' failure';
          badgeIcon = '✗';
        } else if (step.status === 'running') {
          checkbox.checked = true;
          badgeClass += ' loading';
          badgeIcon = '⏳';
        } else {
          checkbox.checked = true;
          badgeClass += ' success';
          badgeIcon = '✓';
        }
      }

      const badge = document.createElement('span');
      badge.className = badgeClass;
      badge.textContent = badgeIcon;

      const textSpan = document.createElement('span');
      textSpan.className = 'midscene-step-text';
      textSpan.textContent = step.text;
      textSpan.dataset.fullText = step.text;

      item.appendChild(checkbox);
      item.appendChild(badge);
      item.appendChild(textSpan);
      if (exportedBadge) item.appendChild(exportedBadge);

      checkbox.addEventListener('change', function () {
        if (this.checked) {
          item.classList.add('checked');
          item.classList.remove('disabled');
        } else {
          item.classList.remove('checked');
          item.classList.add('disabled');
        }
        updateStepCount();
      });

      if (checkbox.checked) {
        item.classList.add('checked');
      } else {
        item.classList.add('disabled');
      }

      container.appendChild(item);
    });

    updateStepCount();
  }

  // ─── Update step count display ─────────────────────────────
  function updateStepCount() {
    const checkboxes = document.querySelectorAll('#midscene-steps-container .midscene-step-checkbox');
    const countEl = document.getElementById('midscene-step-count');
    if (!countEl) return;
    const checked = Array.from(checkboxes).filter(function (cb) { return cb.checked; }).length;
    countEl.textContent = '已选择 ' + checked + ' / ' + checkboxes.length + ' 个步骤';
  }

  // ─── Populate export modal project dropdown ────────────────
  function populateExportProjectDropdown() {
    var selectEl = document.getElementById('midscene-project-select');
    if (!selectEl) return;
    selectEl.innerHTML = '<option value="">— 请选择项目 —</option>';

    try {
      var cached = localStorage.getItem('midscene_project_list');
      if (cached) {
        var projects = JSON.parse(cached);
        projects.forEach(function (p) {
          var opt = document.createElement('option');
          opt.value = p.id;
          opt.textContent = p.name;
          selectEl.appendChild(opt);
        });
      }
    } catch (e) {}

    var createOpt = document.createElement('option');
    createOpt.value = '__CREATE_NEW__';
    createOpt.textContent = '创建项目…';
    selectEl.appendChild(createOpt);

    try {
      var currentId = localStorage.getItem('midscene_project_id');
      if (currentId) {
        selectEl.value = currentId;
      }
    } catch (e) {}

    var newGroup = document.getElementById('midscene-new-project-group');
    var newInput = document.getElementById('midscene-new-project-input');
    if (newInput) newInput.value = '';

    selectEl.onchange = function () {
      if (selectEl.value === '__CREATE_NEW__') {
        if (newGroup) {
          newGroup.style.display = 'block';
          if (newInput) newInput.focus();
        }
      } else {
        if (newGroup) newGroup.style.display = 'none';
        if (newInput) newInput.value = '';
      }
      // 项目切换 → 刷新目录下拉 + 登录方式 + 执行环境 + 页面数据，并按目标项目重新标注已生成步骤
      var targetPid = selectEl.value === '__CREATE_NEW__' ? '' : selectEl.value;
      loadDirectoryDropdown(targetPid);
      loadEnvironmentDropdown(targetPid);
      renderPageDataList(targetPid);
      loadLoginMethods(targetPid).then(function () {
        onLoginTypeChange();
      });
      renderStepsFromLog();
    };

    if (selectEl.value === '__CREATE_NEW__') {
      if (newGroup) newGroup.style.display = 'block';
    }

    // 弹窗打开时主动初始化目录下拉（程序赋值 select.value 不会触发 onchange）
    loadDirectoryDropdown(selectEl.value === '__CREATE_NEW__' ? '' : selectEl.value);
    loadEnvironmentDropdown(selectEl.value === '__CREATE_NEW__' ? '' : selectEl.value);
    renderPageDataList(selectEl.value === '__CREATE_NEW__' ? '' : selectEl.value);
    // 同步加载登录方式并初始化登录区块
    loadLoginMethods(selectEl.value === '__CREATE_NEW__' ? '' : selectEl.value).then(function () {
      initLoginTypeBlock();
    });
  }

  // ─── 目录下拉（加载 / 创建 / 记忆） ────────────────────────
  async function loadDirectoryDropdown(projectId) {
    var selectEl = document.getElementById('midscene-directory-select');
    if (!selectEl) return;
    selectEl.innerHTML = '<option value="">— 请选择目录 —</option>';
    hideNewDirectoryGroup();

    if (!projectId) return;

    var result = await MidsceneAuth.getDirectories(_authToken, projectId);
    if (result.success) {
      result.directories.forEach(function (d) {
        var opt = document.createElement('option');
        opt.value = d.id;
        opt.textContent = d.name;
        selectEl.appendChild(opt);
      });
    }

    // 底部固定"创建目录"选项
    var createOpt = document.createElement('option');
    createOpt.value = '__CREATE_NEW_DIR__';
    createOpt.textContent = '创建目录…';
    selectEl.appendChild(createOpt);

    // 恢复上次选择
    var remembered = getRememberedDirectoryId(projectId);
    if (remembered && result.success &&
        result.directories.some(function (d) { return d.id === remembered; })) {
      selectEl.value = remembered;
    }

    selectEl.onchange = function () {
      if (selectEl.value === '__CREATE_NEW_DIR__') {
        showNewDirectoryGroup();
      } else {
        hideNewDirectoryGroup();
        if (selectEl.value) rememberDirectoryId(projectId, selectEl.value);
      }
    };

    // 若恢复的选择就是创建选项，展开输入
    if (selectEl.value === '__CREATE_NEW_DIR__') showNewDirectoryGroup();
  }

  function showNewDirectoryGroup() {
    var group = document.getElementById('midscene-new-directory-group');
    if (group) group.style.display = 'block';
    var input = document.getElementById('midscene-new-directory-input');
    if (input) { input.value = ''; input.focus(); }
  }

  function hideNewDirectoryGroup() {
    var group = document.getElementById('midscene-new-directory-group');
    if (group) group.style.display = 'none';
    var input = document.getElementById('midscene-new-directory-input');
    if (input) input.value = '';
  }

  // 确保目录就绪：若用户选择"创建目录"，先创建并返回新目录 ID
  async function ensureDirectoryId(projectId) {
    var selectEl = document.getElementById('midscene-directory-select');
    if (!selectEl) return { ok: false, error: '目录下拉不存在' };
    var val = selectEl.value;

    if (val === '__CREATE_NEW_DIR__') {
      var newName = document.getElementById('midscene-new-directory-input').value.trim();
      if (!newName) return { ok: false, error: '请输入新目录名称' };
      var result = await MidsceneAuth.createDirectory(_authToken, projectId, newName);
      if (!result.success) return { ok: false, error: result.error || '创建目录失败' };
      var newId = result.directory.id;
      rememberDirectoryId(projectId, newId);
      // 静默刷新目录下拉
      loadDirectoryDropdown(projectId);
      return { ok: true, directoryId: newId };
    }

    if (!val) return { ok: false, error: '请选择项目目录' };
    return { ok: true, directoryId: val };
  }

  // ─── 登录方式（类型单选 + 角色下拉 + 缓存标记 + 新建） ─────
  var _loginMethods = [];
  var DYNAMIC_VALUE_OPTIONS = ['图形验证码', '短信验证码', '滑块验证', '邮件验证码', '自定义'];

  // 补充步骤动态行
  function addExtraStepRow() {
    var container = document.getElementById('midscene-extra-steps-container');
    if (!container) return;
    var row = document.createElement('div');
    row.className = 'midscene-extra-step';

    var typeRow = document.createElement('div');
    typeRow.className = 'midscene-login-field-row';
    var typeLabel = document.createElement('span');
    typeLabel.className = 'midscene-login-field-label';
    typeLabel.textContent = '动态值类型';
    var typeSelect = document.createElement('select');
    typeSelect.className = 'midscene-new-login-input midscene-extra-type';
    var placeholder = document.createElement('option');
    placeholder.value = ''; placeholder.textContent = '— 请选择动态值 —';
    typeSelect.appendChild(placeholder);
    DYNAMIC_VALUE_OPTIONS.forEach(function (opt) {
      var o = document.createElement('option');
      o.value = opt; o.textContent = opt;
      typeSelect.appendChild(o);
    });
    typeRow.appendChild(typeLabel);
    typeRow.appendChild(typeSelect);
    row.appendChild(typeRow);

    var customRow = document.createElement('div');
    customRow.className = 'midscene-login-field-row midscene-extra-custom-row';
    customRow.style.display = 'none';
    var customLabel = document.createElement('span');
    customLabel.className = 'midscene-login-field-label';
    customLabel.textContent = '自定义名称';
    var customInput = document.createElement('input');
    customInput.type = 'text';
    customInput.className = 'midscene-new-login-input midscene-extra-custom';
    customInput.placeholder = '请输入动态值名称';
    customRow.appendChild(customLabel);
    customRow.appendChild(customInput);
    row.appendChild(customRow);

    typeSelect.onchange = function () {
      customRow.style.display = (typeSelect.value === '自定义') ? 'flex' : 'none';
    };

    var descRow = document.createElement('div');
    descRow.className = 'midscene-login-field-row';
    var descLabel = document.createElement('span');
    descLabel.className = 'midscene-login-field-label';
    descLabel.textContent = '补充步骤';
    var descInput = document.createElement('input');
    descInput.type = 'text';
    descInput.className = 'midscene-new-login-input midscene-extra-desc';
    descInput.placeholder = '处理步骤，如：识别图形验证码并填入';
    var removeBtn = document.createElement('button');
    removeBtn.type = 'button';
    removeBtn.className = 'midscene-extra-step-remove';
    removeBtn.textContent = '删除';
    removeBtn.onclick = function () { container.removeChild(row); };
    descRow.appendChild(descLabel);
    descRow.appendChild(descInput);
    descRow.appendChild(removeBtn);
    row.appendChild(descRow);

    container.appendChild(row);
  }

  // 确认保存新建登录账号（账号即角色名，点击即落库并自动选中）
  async function saveNewLoginMethod(projectId, type) {
    var loginUrl = document.getElementById('midscene-new-login-url').value.trim();
    var username = document.getElementById('midscene-new-login-username').value.trim();
    var password = document.getElementById('midscene-new-login-password').value;
    var stepsResult = collectExtraSteps();
    if (!stepsResult.ok) return { ok: false, error: stepsResult.error };
    if (!loginUrl) return { ok: false, error: '请输入登录网址' };
    if (!username || !password) return { ok: false, error: '请输入账号和密码' };
    var result = await MidsceneAuth.createLoginMethod(_authToken, {
      projectId: projectId, type: type,
      name: type + '登录-' + username,
      roleName: username, loginUrl: loginUrl,
      username: username, password: password,
      stepsNlp: stepsResult.stepsNlp || undefined
    });
    if (!result.success) return { ok: false, error: result.error || '创建登录方式失败' };
    await loadLoginMethods(projectId);
    renderLoginRoleSelect(type);
    var selectEl = document.getElementById('midscene-login-role-select');
    if (selectEl) selectEl.value = result.method.id;
    onLoginRoleChange();
    localStorage.setItem('midscene_lastLoginRole_' + projectId + '_' + type, result.method.id);
    // 清空表单
    document.getElementById('midscene-new-login-url').value = '';
    document.getElementById('midscene-new-login-username').value = '';
    document.getElementById('midscene-new-login-password').value = '';
    var container = document.getElementById('midscene-extra-steps-container');
    if (container) container.innerHTML = '';
    return { ok: true, id: result.method.id };
  }

  // 收集补充步骤 → stepsNlp 存储文本（[动态] 前缀）
  function collectExtraSteps() {
    var container = document.getElementById('midscene-extra-steps-container');
    if (!container) return { ok: true, stepsNlp: '' };
    var rows = container.querySelectorAll('.midscene-extra-step');
    var lines = [];
    for (var i = 0; i < rows.length; i++) {
      var type = rows[i].querySelector('.midscene-extra-type').value;
      var custom = rows[i].querySelector('.midscene-extra-custom').value.trim();
      var desc = rows[i].querySelector('.midscene-extra-desc').value.trim();
      if (!type) return { ok: false, error: '请选择补充步骤的动态值类型' };
      if (type === '自定义' && !custom) return { ok: false, error: '请输入自定义动态值名称' };
      if (!desc) return { ok: false, error: '请填写补充步骤内容' };
      lines.push('[动态] ' + desc);
    }
    return { ok: true, stepsNlp: lines.join('\n') };
  }

  function getSelectedLoginType() {
    var radios = document.getElementsByName('midscene-login-type');
    for (var i = 0; i < radios.length; i++) {
      if (radios[i].checked) return radios[i].value;
    }
    return '';
  }

  function setSelectedLoginType(type) {
    var radios = document.getElementsByName('midscene-login-type');
    for (var i = 0; i < radios.length; i++) {
      radios[i].checked = (radios[i].value === type);
    }
    onLoginTypeChange();
  }

  function onLoginTypeChange() {
    var type = getSelectedLoginType();
    var roleGroup = document.getElementById('midscene-login-role-group');
    var newGroup = document.getElementById('midscene-new-login-group');
    if (type && type !== 'none') {
      if (roleGroup) roleGroup.style.display = 'block';
      renderLoginRoleSelect(type);
    } else {
      if (roleGroup) roleGroup.style.display = 'none';
      if (newGroup) newGroup.style.display = 'none';
    }
  }

  function renderLoginRoleSelect(type) {
    var selectEl = document.getElementById('midscene-login-role-select');
    if (!selectEl) return;
    selectEl.innerHTML = '<option value="">— 请选择登录角色 —</option>';
    var filtered = _loginMethods.filter(function (m) { return m.type === type; });
    filtered.forEach(function (m) {
      var opt = document.createElement('option');
      opt.value = m.id;
      var cacheText = m.cacheStatus === 'cached' ? '（已执行过，有缓存）' : '（未缓存）';
      opt.textContent = (m.username || m.name) + cacheText;
      selectEl.appendChild(opt);
    });
    var newOpt = document.createElement('option');
    newOpt.value = '__NEW__';
    newOpt.textContent = '新建登录账号…';
    selectEl.appendChild(newOpt);

    // 恢复上次角色
    var projectId = getCurrentProjectId();
    var remembered = projectId ? (localStorage.getItem('midscene_lastLoginRole_' + projectId + '_' + type) || '') : '';
    if (remembered && filtered.some(function (m) { return m.id === remembered; })) {
      selectEl.value = remembered;
    }
    onLoginRoleChange();
  }

  function onLoginRoleChange() {
    var selectEl = document.getElementById('midscene-login-role-select');
    var newGroup = document.getElementById('midscene-new-login-group');
    var hint = document.getElementById('midscene-login-cache-hint');
    if (!selectEl) return;
    if (selectEl.value === '__NEW__') {
      if (newGroup) newGroup.style.display = 'block';
      if (hint) hint.style.display = 'none';
    } else {
      if (newGroup) newGroup.style.display = 'none';
      var m = _loginMethods.find(function (x) { return x.id === selectEl.value; });
      if (hint && m) {
        hint.style.display = 'block';
        if (m.cacheStatus === 'cached') {
          hint.className = 'midscene-login-cache-hint cached';
          hint.textContent = '已执行过，有缓存（登录阶段将直接命中缓存，速度更快）';
        } else {
          hint.className = 'midscene-login-cache-hint uncached';
          hint.textContent = '未缓存（首次执行将由 AI 生成登录缓存，之后提速）';
        }
      } else if (hint) {
        hint.style.display = 'none';
      }
    }
  }

  async function loadLoginMethods(projectId) {
    _loginMethods = [];
    if (!projectId) return;
    var result = await MidsceneAuth.getLoginMethods(_authToken, projectId);
    if (result.success) _loginMethods = result.methods || [];
    // 登录方式加载完后再刷新一次：新建执行环境的「默认登录账户」下拉依赖这份列表
    syncEnvironmentVisibility();
  }

  function initLoginTypeBlock() {
    // 关键：类型单选必须绑定 change 事件，否则选择 CAS/本地登录后角色下拉永不显示
    var radios = document.getElementsByName('midscene-login-type');
    for (var ri = 0; ri < radios.length; ri++) {
      radios[ri].onchange = onLoginTypeChange;
    }
    setSelectedLoginType('');
    var roleSelect = document.getElementById('midscene-login-role-select');
    if (roleSelect) roleSelect.onchange = onLoginRoleChange;
    var addStepBtn = document.getElementById('midscene-add-extra-step');
    if (addStepBtn) addStepBtn.onclick = addExtraStepRow;
    var saveBtn = document.getElementById('midscene-save-login-btn');
    if (saveBtn) {
      saveBtn.onclick = async function () {
        var projectId = getCurrentProjectId();
        var type = getSelectedLoginType();
        if (!projectId || !type || type === 'none') return;
        saveBtn.disabled = true;
        saveBtn.textContent = '保存中…';
        try {
          var r = await saveNewLoginMethod(projectId, type);
          if (r.ok) {
            showStatus('登录账号已保存', 'success');
          } else {
            showStatus(r.error, 'error');
          }
        } finally {
          saveBtn.disabled = false;
          saveBtn.textContent = '确认保存';
        }
      };
    }
    var container = document.getElementById('midscene-extra-steps-container');
    if (container) container.innerHTML = '';
  }

  // 确保 loginMethodId 就绪（免登录 → ''；新建角色 → 先创建；已选 → 原 id）
  async function ensureLoginMethodId(projectId) {
    var type = getSelectedLoginType();
    if (!type) return { ok: false, error: '请选择登录方式' };
    if (type === 'none') return { ok: true, loginMethodId: '' };

    var selectEl = document.getElementById('midscene-login-role-select');
    var val = selectEl ? selectEl.value : '';

    if (val === '__NEW__') {
      var saved = await saveNewLoginMethod(projectId, type);
      if (!saved.ok) return { ok: false, error: saved.error };
      return { ok: true, loginMethodId: saved.id };
    }

    if (!val) return { ok: false, error: '请选择登录角色，或新建登录角色' };
    localStorage.setItem('midscene_lastLoginRole_' + projectId + '_' + type, val);
    return { ok: true, loginMethodId: val };
  }

  // ─── Form persistence ──────────────────────────────────────
  var STORAGE_KEY = 'midscene_export_form';

  function saveFormValues() {
    var selectEl = document.getElementById('midscene-project-select');
    var data = {
      projectId: selectEl ? selectEl.value : '',
      testUrl: document.getElementById('midscene-test-url').value
    };
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(data)); } catch (e) {}
  }

  function loadFormValues(freshUrl) {
    try {
      var raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        var data = JSON.parse(raw);
        if (data.testUrl) document.getElementById('midscene-test-url').value = data.testUrl;
      }
    } catch (e) {}
    var testUrlEl = document.getElementById('midscene-test-url');
    if (testUrlEl && freshUrl) {
      testUrlEl.value = freshUrl;
    }
  }

  // ─── UI: Show the modal ────────────────────────────────────
  function showModal(freshUrl) {
    populateExportProjectDropdown();
    const overlay = document.getElementById('midscene-modal-overlay');
    if (overlay) overlay.classList.add('active');
    loadFormValues(freshUrl);
    hideBanner();
    var caseNameInput = document.getElementById('midscene-case-name');
    if (caseNameInput) caseNameInput.value = '';
    setAdvancedOpen(false);
  }

  // 「高级」折叠（定位精度）：每次打开弹窗默认收起
  function setAdvancedOpen(open) {
    var toggle = document.getElementById('midscene-advanced-toggle');
    var body = document.getElementById('midscene-advanced-body');
    if (toggle) toggle.setAttribute('aria-expanded', open ? 'true' : 'false');
    if (body) body.style.display = open ? 'block' : 'none';
  }

  function hideModal() {
    const overlay = document.getElementById('midscene-modal-overlay');
    if (overlay) overlay.classList.remove('active');
  }

  // ─── Refresh current tab URL ───────────────────────────────
  function refreshCurrentUrl(callback) {
    refreshPageUrl(callback);
  }

  // ─── Main export handler ───────────────────────────────────
  function handleExport() {
    if (_state !== STATE.READY) {
      showAuthOverlay();
      return;
    }
    refreshCurrentUrl(function (url) {
      // 先打开弹窗（初始化项目下拉），再按弹窗选中项目渲染步骤列表
      showModal(url);
      renderStepsFromLog();
    });
  }

  // 对话区里响应含失败标记的用户气泡文本（按用户气泡切分响应区段）
  function collectFailedBubbleTexts() {
    var failed = [];
    var bubbles = document.querySelectorAll('#root .user-message-bubble');
    Array.prototype.forEach.call(bubbles, function (bubble) {
      if (MidsceneStepStatus.hasFailedMarker(collectAssistantText(bubble))) {
        failed.push(MidsceneStepStatus.normalizeStepText(bubble.textContent));
      }
    });
    return failed;
  }

  // 从步骤日志渲染列表（按弹窗选中项目标注已生成指纹）
  function renderStepsFromLog() {
    var currentPid = getCurrentProjectId();
    var selectEl = document.getElementById('midscene-project-select');
    var selectedPid = selectEl && selectEl.value && selectEl.value !== '__CREATE_NEW__'
        ? selectEl.value : currentPid;
    var log = getStepLog(currentPid);
    // 步骤文本或对话区响应里出现 Task failed 的步骤一定是失败的，纠正录制时可能误判的状态并写回日志
    var corrected = MidsceneStepStatus.correctFailedSteps(log, collectFailedBubbleTexts());
    var changed = corrected.some(function (e, i) { return e.status !== log[i].status; });
    if (changed) {
      var all = readStepLogAll();
      all[currentPid] = corrected;
      writeStepLogAll(all);
    }
    console.log('[STP-DIAG] renderStepsFromLog 当前项目:', currentPid, '弹窗项目:', selectedPid, '日志条数:', log.length, '纠正为失败:', changed ? corrected.filter(function (e, i) { return e.status !== log[i].status; }).length : 0);
    var steps = annotateExported(corrected.map(function (e) {
      return { text: e.text, status: e.status, exported: null };
    }), selectedPid);
    renderStepList(steps);
  }

  // ─── 确认弹窗（替代浏览器原生 confirm，Promise 化） ────────────
  // MV3 扩展页内禁用内联事件，按钮在 waitForElements 里用 bindOnce 绑定；
  // 关闭按钮 / 遮罩点击 / Esc 一律按「取消」处理。
  var _confirmResolve = null;

  /**
   * @param {object} [options] { title, message, confirmText, cancelText, danger }
   * @returns {Promise<boolean>} true=用户确认
   */
  function stpConfirm(options) {
    options = options || {};
    var overlay = document.getElementById('midscene-confirm-overlay');
    if (!overlay) return Promise.resolve(window.confirm(options.message || '确定执行该操作吗？'));
    // 上一个确认框还没关闭时再弹新的：旧的按取消收敛，避免 Promise 悬挂
    if (_confirmResolve) closeConfirm(false);
    document.getElementById('midscene-confirm-title').textContent = options.title || '确认操作';
    document.getElementById('midscene-confirm-message').textContent = options.message || '';
    document.getElementById('midscene-confirm-ok').textContent = options.confirmText || '确定';
    document.getElementById('midscene-confirm-cancel').textContent = options.cancelText || '取消';
    overlay.classList.toggle('danger', options.danger !== false);
    overlay.classList.add('active');
    // 危险操作默认聚焦「取消」，回车不会误触；普通操作聚焦「确定」
    var focusTarget = options.danger === false
      ? document.getElementById('midscene-confirm-ok')
      : document.getElementById('midscene-confirm-cancel');
    if (focusTarget) focusTarget.focus();
    return new Promise(function (resolve) { _confirmResolve = resolve; });
  }

  function closeConfirm(result) {
    var overlay = document.getElementById('midscene-confirm-overlay');
    if (!overlay || !overlay.classList.contains('active')) return;
    overlay.classList.remove('active');
    var resolve = _confirmResolve;
    _confirmResolve = null;
    if (resolve) resolve(!!result);
  }

  // ─── 清空：只删除「历史录制的步骤」（所有项目的步骤日志 + 已生成用例指纹） ──
  // 红线：绝不动登录态与连接配置（midscene_auth_token / midscene_auth_username /
  //       midscene_platform_url / midscene_project_list / midscene_project_id 等），
  //       也不调用 localStorage.clear()，避免用户清步骤后被踢回登录页。
  // 注意：入口在侧边栏顶部工具栏，与"当前项目"无关，因此按全项目维度清空；
  // 只清 DOM 不写回 localStorage 的话，重开面板历史会复活，所以必须落盘清空。
  async function handleClearHistory() {
    var ok = await stpConfirm({
      title: '清除历史步骤',
      message: '将清除所有项目的步骤日志与"已生成用例"标记，且无法恢复。\n登录信息、平台地址、项目选择均保留，已同步到平台的用例不受影响。',
      confirmText: '清除'
    });
    if (!ok) return;
    // 1) 步骤日志（全项目维度）
    writeStepLogAll({});
    // 2) 已生成用例指纹（全项目维度）
    try {
      localStorage.setItem(EXPORTED_KEY, '{}');
    } catch (e) {}
    // 3) 录制时收集的页面数据（与步骤日志一起清除）
    try { localStorage.removeItem(PAGE_DATA_KEY); } catch (e) {}
    // 4) 重设执行结果监听基线：页面中已有的对话/失败文本不当作新步骤被重新记录
    var bubbles = document.querySelectorAll('.user-message-bubble');
    _lastSeenBubbleText = bubbles.length
        ? (bubbles[bubbles.length - 1].textContent || '').trim() : '';
    _baselineFailSigs = snapshotFailSigs();
    _lastSettleText = '';
    _stableCount = 0;
    if (_settleTimer) { clearTimeout(_settleTimer); _settleTimer = null; }
    // 5) 同步清空导出弹窗中的步骤列表、页面数据清单与计数
    renderStepList([]);
    renderPageDataList(exportTargetProjectId());
    console.log('[STP-DIAG] 已清除历史录制步骤（登录信息与平台地址保留）');
  }

  // ─── Form validation ───────────────────────────────────────
  function validateForm() {
    var selectEl = document.getElementById('midscene-project-select');
    var projectValue = selectEl ? selectEl.value : '';
    var isNewProject = projectValue === '__CREATE_NEW__';
    var dirSelectEl = document.getElementById('midscene-directory-select');
    var dirValue = dirSelectEl ? dirSelectEl.value : '';
    var caseName = document.getElementById('midscene-case-name').value.trim();
    var testUrl = document.getElementById('midscene-test-url').value.trim();
    var checkboxes = document.querySelectorAll('#midscene-steps-container .midscene-step-checkbox');
    var checkedCount = Array.from(checkboxes).filter(function (cb) { return cb.checked; }).length;

    var errors = [];
    if (isNewProject) {
      var newName = document.getElementById('midscene-new-project-input').value.trim();
      if (!newName) errors.push('请输入新项目名称');
    } else if (!projectValue) {
      errors.push('请选择项目');
    }
    // 目录必选（新项目时目录在创建项目后再选，这里仅对已有项目校验）
    if (!isNewProject) {
      if (!dirValue) {
        errors.push('请选择项目目录');
      } else if (dirValue === '__CREATE_NEW_DIR__') {
        var newDirName = document.getElementById('midscene-new-directory-input').value.trim();
        if (!newDirName) errors.push('请输入新目录名称');
      }
    }
    // 选了执行环境：测试网址与登录方式由环境决定，不在这里校验
    var envSelect = document.getElementById('midscene-environment-select');
    var envValue = envSelect ? envSelect.value : '';
    var usesEnv = !!envValue;
    if (envValue === '__CREATE_NEW_ENV__') {
      var envName = document.getElementById('midscene-new-environment-name').value.trim();
      var envUrl = document.getElementById('midscene-new-environment-url').value.trim();
      if (!envName) errors.push('请输入环境名称');
      if (!envUrl) errors.push('请输入环境地址');
    }
    // 登录方式必选
    var loginType = getSelectedLoginType();
    if (usesEnv) {
      // 由环境的默认登录账户决定登录方式
    } else if (!loginType) {
      errors.push('请选择登录方式');
    } else if (loginType !== 'none') {
      var roleSelect = document.getElementById('midscene-login-role-select');
      var roleVal = roleSelect ? roleSelect.value : '';
      if (!roleVal) {
        errors.push('请选择登录账号，或新建登录账号');
      } else if (roleVal === '__NEW__') {
        var newUrl = document.getElementById('midscene-new-login-url').value.trim();
        var newUser = document.getElementById('midscene-new-login-username').value.trim();
        var newPwd = document.getElementById('midscene-new-login-password').value;
        if (!newUrl || !newUser || !newPwd) errors.push('请完整填写新建登录账号的信息（网址/账号/密码）');
        var stepsCheck = collectExtraSteps();
        if (!stepsCheck.ok) errors.push(stepsCheck.error);
      }
    }
    if (!caseName) errors.push('请输入用例名称');
    if (!testUrl && !usesEnv) errors.push('请输入测试网址');
    if (checkedCount === 0) errors.push('请至少选择一个测试步骤');
    // 带了页面数据的步骤必须选执行环境：数据要写进该环境的变量里，步骤里的占位符才有取值
    var hasPageData = Object.keys(collectCheckedPageData(getCurrentProjectId())).length > 0;
    if (hasPageData && (!envSelect || !envSelect.value)) {
      errors.push('勾选的步骤里有页面数据，请选择执行环境');
    }

    return { valid: errors.length === 0, errors: errors };
  }

  // ─── Banner helpers ────────────────────────────────────────
  var _bannerTimer = null;

  function showBanner(msg, type) {
    var banner = document.getElementById('midscene-msg-banner');
    if (!banner) return;
    if (_bannerTimer) { clearTimeout(_bannerTimer); _bannerTimer = null; }
    banner.classList.remove('hide', 'show');
    banner.style.display = '';
    banner.textContent = msg;
    banner.className = 'midscene-msg-banner ' + (type || 'error');
    void banner.offsetWidth;
    banner.classList.add('show');
    var body = document.getElementById('midscene-modal-body');
    if (body) body.scrollTop = 0;
    var duration = type === 'error' ? 8000 : 5000;
    _bannerTimer = setTimeout(function () { dismissBanner(banner); }, duration);
  }

  function dismissBanner(banner) {
    if (!banner) return;
    banner.classList.remove('show');
    banner.classList.add('hide');
    setTimeout(function () {
      banner.classList.remove('hide');
      banner.style.display = 'none';
    }, 300);
  }

  function hideBanner() {
    if (_bannerTimer) { clearTimeout(_bannerTimer); _bannerTimer = null; }
    var banner = document.getElementById('midscene-msg-banner');
    if (banner) {
      banner.classList.remove('show');
      banner.classList.add('hide');
      setTimeout(function () {
        banner.classList.remove('hide');
        banner.style.display = 'none';
      }, 300);
    }
  }

  function showValidationErrors(errors) {
    showBanner(errors.join('；'), 'error');
  }

  // ─── Platform API integration ──────────────────────────────
  var DEFAULT_PLATFORM_URL = 'http://10.3.71.229:8081';
  var PLATFORM_URL_KEY = 'midscene_platform_url';

  /**
   * 读取用户配置的平台地址（不回落默认值）
   * 空字符串表示“未配置”，登录页据此禁用登录按钮
   */
  function getStoredPlatformUrl() {
    try {
      return (localStorage.getItem(PLATFORM_URL_KEY) || '').trim();
    } catch (e) { return ''; }
  }

  /** 归一化地址：去空白、去尾部斜杠；缺协议时补 http://（允许输入 ip:port） */
  function normalizePlatformUrl(raw) {
    var value = (raw || '').trim();
    if (!value) return '';
    if (value.indexOf('://') < 0) value = 'http://' + value;
    // 去尾部斜杠，避免拼出 //api/platform/... 被网关判成 404
    return value.replace(/\/+$/, '');
  }

  function savePlatformUrl(url) {
    try { localStorage.setItem(PLATFORM_URL_KEY, url); } catch (e) {}
  }

  function getPlatformUrl() {
    try {
      return localStorage.getItem(PLATFORM_URL_KEY) || DEFAULT_PLATFORM_URL;
    } catch (e) { return DEFAULT_PLATFORM_URL; }
  }

  function setBtnLoading(loading) {
    var btn = document.getElementById('midscene-modal-copy-btn');
    if (!btn) return;
    if (loading) {
      btn.disabled = true;
      btn._origText = btn.textContent;
      btn.textContent = '⏳ 正在生成...';
    } else {
      btn.disabled = false;
      if (btn._origText) {
        btn.textContent = btn._origText;
        delete btn._origText;
      }
    }
  }

  // 收集勾选步骤的原始文本（去冒号前缀）
  function collectCheckedStepTexts() {
    var checkboxes = document.querySelectorAll('#midscene-steps-container .midscene-step-checkbox');
    var stepActions = [];
    checkboxes.forEach(function (cb) {
      if (cb.checked) {
        var stepItem = cb.closest('.midscene-step-item');
        var textEl = stepItem ? stepItem.querySelector('.midscene-step-text') : null;
        if (textEl) {
          stepActions.push(normalizeForCompare(textEl.dataset.fullText || textEl.textContent));
        }
      }
    });
    return stepActions;
  }

  /**
   * 勾选步骤 → 统一步骤列表（结构化）。Playground 步骤日志承载意图文本，映射为 act 步
   * （opType=aiAct，引擎意图驱动）；[动态]/【动态】 行 cacheable=false。与平台 steps 真相源对齐。
   */
  function collectCheckedSteps() {
    var texts = collectCheckedStepTexts();
    var steps = [];
    for (var i = 0; i < texts.length; i++) {
      var raw = texts[i];
      if (!raw) continue;
      var dynamic = raw.indexOf('[动态]') >= 0 || raw.indexOf('【动态】') >= 0;
      var text = raw.replace(/\[动态\]/g, '').replace(/【动态】/g, '').trim();
      steps.push({
        id: 'p' + i,
        type: 'act',
        name: text,
        params: { text: text },
        cacheable: !dynamic
      });
    }
    return steps;
  }

  /**
   * 导出弹窗里的 Midscene 调优项：
   * - 深度定位：勾选返回 true，否则 false（默认勾选）
   * - 重规划次数：1–50 的整数才返回，留空 / 越界返回 0（调用方不下发）
   */
  function readDeepLocate() {
    var el = document.getElementById('midscene-deep-locate');
    return !!(el && el.checked);
  }

  function readReplanLimit() {
    var el = document.getElementById('midscene-replan-limit');
    if (!el) return 0;
    var n = Number(String(el.value || '').trim());
    if (!isFinite(n) || Math.floor(n) !== n || n < 1 || n > 50) return 0;
    return n;
  }

  /**
   * 一键同步平台（一步式）：
   * 确保 projectId 与 directoryId 就绪（必要时创建），拼接 NLP 调用
   * POST /api/platform/execute/create-and-execute
   */
  async function sendToPlatform() {
    var selectEl = document.getElementById('midscene-project-select');
    var projectValue = selectEl ? selectEl.value : '';
    var isNewProject = projectValue === '__CREATE_NEW__';

    var caseName = document.getElementById('midscene-case-name').value.trim();
    var testUrl = document.getElementById('midscene-test-url').value.trim();
    var platformUrl = getPlatformUrl();
    var token = _authToken;

    if (!token) {
      return { success: false, error: '登录已过期，请刷新插件后重新登录' };
    }

    var stepActions = collectCheckedStepTexts();
    // 勾选步骤里带的页面数据（步骤日志与页面数据都按当前项目保存，导出到别的项目时一并带上）
    var midsceneJsonByStep = collectCheckedPageData(getCurrentProjectId());

    // 登录已抽象为登录角色（loginMethodId）传递，网址走独立字段 targetUrl——
    // 不拼进 NLP 文本（与平台逻辑一致：NLP 只承载业务步骤）
    var nlpText = stepActions.join('\n');
    if (!nlpText) {
      return { success: false, error: '请至少选择一个测试步骤' };
    }
    // 统一步骤列表（结构化真相源）：平台有 steps 时派生 nlp、按 opType 分发
    var stepsArray = collectCheckedSteps();

    setBtnLoading(true);

    try {
      var projectId;

      if (isNewProject) {
        var newName = document.getElementById('midscene-new-project-input').value.trim();
        var createResult = await MidsceneAuth.createProject(token, newName);
        if (!createResult.success) {
          throw new Error(createResult.error || '创建项目失败');
        }
        projectId = createResult.project.id;
        var projectName = createResult.project.name;
        saveProjectToCache(projectId, projectName);
        try {
          var cachedList = JSON.parse(localStorage.getItem('midscene_project_list') || '[]');
          cachedList = cachedList.filter(function (p) { return p.id !== projectId; });
          cachedList.push({ id: projectId, name: projectName });
          localStorage.setItem('midscene_project_list', JSON.stringify(cachedList));
        } catch (e) {}
        populateExportProjectDropdown();
        // 新项目：重新加载目录下拉（新项目初始无目录，引导创建）
        loadDirectoryDropdown(projectId);
      } else {
        projectId = projectValue;
      }

      if (!projectId) {
        throw new Error('项目ID无效');
      }

      // 确保目录就绪（新项目场景：用户需在目录下拉选择"创建目录"）
      var dirResult = await ensureDirectoryId(projectId);
      if (!dirResult.ok) {
        throw new Error(dirResult.error);
      }
      var directoryId = dirResult.directoryId;

      // 确保执行环境就绪（新建环境：先在平台创建）
      var envResult = await ensureEnvironmentId(projectId);
      if (!envResult.ok) {
        throw new Error(envResult.error);
      }
      var environmentId = envResult.environmentId;

      // 确保登录方式就绪（新建角色场景：先创建）。
      // 选了执行环境时不指定登录方式，由平台取环境的默认登录账户
      var loginMethodId = '';
      if (!environmentId) {
        var loginResult = await ensureLoginMethodId(projectId);
        if (!loginResult.ok) {
          throw new Error(loginResult.error);
        }
        loginMethodId = loginResult.loginMethodId;
      }

      // 页面数据：勾选步骤里带的页面数据 → midsceneJson，由平台写入所选执行环境
      var midsceneJson = Object.keys(midsceneJsonByStep).length ? midsceneJsonByStep : undefined;

      var resp = await fetch(platformUrl + '/api/platform/execute/create-and-execute', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Authorization': 'Bearer ' + token
        },
        body: JSON.stringify({
          projectId: projectId,
          directoryId: directoryId,
          loginMethodId: loginMethodId || undefined,
          name: caseName,
          nlp: nlpText,
          steps: stepsArray.length ? JSON.stringify(stepsArray) : undefined,
          // 选了执行环境时不传测试网址，由平台按环境地址处理
          targetUrl: (environmentId ? '' : testUrl) || undefined,
          environmentId: environmentId || undefined,
          midsceneJson: midsceneJson,
          // Midscene 调优：不勾选 / 留空时不下发，平台与执行机按默认处理
          deepLocate: readDeepLocate() || undefined,
          replanningCycleLimit: readReplanLimit() || undefined
        })
      });

      if (!resp.ok) {
        if (resp.status === 401) {
          clearAuthData();
          hideModal();
          showAuthOverlay();
          throw new Error('登录已过期，请重新登录');
        }
        var errData = await resp.json().catch(function () { return {}; });
        throw new Error(errData.error || '创建测试用例失败');
      }

      var result = await resp.json();
      saveFormValues();
      rememberEnvironment(projectId);

      // 记录已生成步骤指纹（无论执行是否成功，用例均已创建）
      recordExportedSteps(projectId, stepActions, caseName, result.caseId || '');
      markStepsAsExportedInModal(caseName, stepActions);

      var conflicts = Array.isArray(result.pageDataConflicts) ? result.pageDataConflicts : [];
      var conflictTip = conflicts.length ? '；环境里已有取值的字段保留了原值：' + conflicts.join('、') : '';

      if (result.success === false) {
        return {
          success: true,
          warning: true,
          caseName: caseName,
          message: '用例「' + caseName + '」已创建，执行服务离线无法执行' + conflictTip
        };
      }

      return {
        success: true,
        caseName: caseName,
        warning: conflicts.length > 0,
        message: '用例「' + caseName + '」已创建并开始执行' + conflictTip
      };

    } catch (e) {
      return { success: false, error: e.message || '网络错误，请检查平台是否已启动' };
    } finally {
      setBtnLoading(false);
    }
  }

  // 同步成功后，即时把弹窗中对应步骤标记为"已生成"
  function markStepsAsExportedInModal(caseName, stepTexts) {
    var normSet = {};
    stepTexts.forEach(function (t) { normSet[normalizeForCompare(t)] = true; });
    var items = document.querySelectorAll('#midscene-steps-container .midscene-step-item');
    items.forEach(function (item) {
      var textEl = item.querySelector('.midscene-step-text');
      if (!textEl) return;
      var raw = textEl.dataset.fullText || textEl.textContent;
      if (normSet[normalizeForCompare(raw)]) {
        var cb = item.querySelector('.midscene-step-checkbox');
        if (cb) { cb.checked = false; }
        item.classList.remove('checked');
        item.classList.add('disabled', 'exported');
        var badge = item.querySelector('.midscene-step-status');
        if (badge) { badge.className = 'midscene-step-status exported'; badge.textContent = '↺'; }
        if (!item.querySelector('.midscene-step-exported-badge')) {
          var eb = document.createElement('span');
          eb.className = 'midscene-step-exported-badge';
          eb.textContent = '已生成: ' + caseName;
          eb.title = '该步骤已生成过用例：' + caseName;
          item.appendChild(eb);
        }
      }
    });
    updateStepCount();
  }

  // ─── Generate handler ──────────────────────────────────────
  function handleCopy() {
    var validation = validateForm();
    if (!validation.valid) {
      showValidationErrors(validation.errors);
      return;
    }

    sendToPlatform().then(function (result) {
      if (result.success) {
        var isWarning = result.warning || result.message.indexOf('离线') >= 0 || result.message.indexOf('无法执行') >= 0;
        showBanner(result.message, isWarning ? 'warning' : 'success');
      } else {
        showBanner(result.error, 'error');
      }
    });
  }

  // ─── Project cache helpers ─────────────────────────────────
  function saveProjectToCache(projectId, projectName) {
    try {
      localStorage.setItem('midscene_project_id', projectId);
      localStorage.setItem('midscene_project_name', projectName);
    } catch (e) {}
  }

  function getCachedProjectName() {
    try { return localStorage.getItem('midscene_project_name') || ''; } catch (e) { return ''; }
  }

  // ─── Token persistence helpers ─────────────────────────────
  function clearAuthData() {
    _authToken = null;
    _currentUser = null;
    _state = STATE.UNAUTHENTICATED;
    try {
      localStorage.removeItem('midscene_auth_token');
      localStorage.removeItem('midscene_auth_username');
    } catch (e) {}
    updateToolbarDisplay();
    updateExportBtnState();
  }

  async function handleLogout() {
    var ok = await stpConfirm({
      title: '退出登录',
      message: '确定要退出当前账号吗？退出后需要重新登录才能继续导出用例。'
    });
    if (!ok) return;
    clearAuthData();
    hideProjectDialog();
    showAuthOverlay();
  }

  function updateToolbarDisplay() {
    var userEl = document.getElementById('midscene-user-display');
    var logoutBtn = document.getElementById('midscene-logout-btn');
    if (_state === STATE.READY && _currentUser) {
      if (userEl) {
        userEl.textContent = '用户: ' + (_currentUser.displayName || _currentUser.username);
        userEl.style.display = '';
      }
      if (logoutBtn) logoutBtn.style.display = '';
    } else {
      if (userEl) userEl.style.display = 'none';
      if (logoutBtn) logoutBtn.style.display = 'none';
    }
  }

  // ─── Auth overlay ──────────────────────────────────────────
  /**
   * 按“平台地址是否已配置”同步登录按钮与提示
   * 注意：地址为空时按钮**不禁用**——禁用会让用户点下去毫无反馈；
   * 改为点击后由 handleLogin 给出明确提示并聚焦地址框。仅登录请求进行中才禁用。
   */
  function syncAuthLoginButton() {
    var urlEl = document.getElementById('midscene-auth-platform-url');
    var btn = document.getElementById('midscene-auth-login-btn');
    var hint = document.getElementById('midscene-auth-url-hint');
    var hasUrl = !!(urlEl && normalizePlatformUrl(urlEl.value));

    if (btn) btn.disabled = !!_loginBusy;
    if (hint) {
      if (hasUrl) hint.classList.remove('show');
      else hint.classList.add('show');
    }
  }

  /**
   * 用已保存地址回填登录页地址框
   * @param {boolean} force true=强制覆盖（地址弹窗保存后）；默认仅填空框，避免打断用户正在输入
   */
  function hydrateAuthPlatformUrl(force) {
    var urlEl = document.getElementById('midscene-auth-platform-url');
    if (urlEl && (force || !urlEl.value.trim())) {
      urlEl.value = getStoredPlatformUrl();
    }
    syncAuthLoginButton();
  }

  function showAuthOverlay() {
    var overlay = document.getElementById('midscene-auth-overlay');
    if (overlay) overlay.classList.add('active');
    var errorEl = document.getElementById('midscene-auth-error');
    if (errorEl) errorEl.classList.remove('show');
    var usernameEl = document.getElementById('midscene-auth-username');
    var passwordEl = document.getElementById('midscene-auth-password');
    var platformUrlEl = document.getElementById('midscene-auth-platform-url');
    if (usernameEl) usernameEl.value = '';
    if (passwordEl) passwordEl.value = '';
    if (platformUrlEl) platformUrlEl.value = '';
    hydrateAuthPlatformUrl();
  }

  function hideAuthOverlay() {
    var overlay = document.getElementById('midscene-auth-overlay');
    if (overlay) overlay.classList.remove('active');
  }

  /** 统一展示登录错误（同时用于清空） */
  function setLoginError(text) {
    var errorEl = document.getElementById('midscene-auth-error');
    if (!errorEl) return;
    if (text) {
      errorEl.textContent = text;
      errorEl.classList.add('show');
    } else {
      errorEl.textContent = '';
      errorEl.classList.remove('show');
    }
  }

  async function handleLogin() {
    if (_loginBusy) return;

    var usernameEl = document.getElementById('midscene-auth-username');
    var passwordEl = document.getElementById('midscene-auth-password');
    var urlEl = document.getElementById('midscene-auth-platform-url');
    var btn = document.getElementById('midscene-auth-login-btn');

    // 平台地址必填：给出明确提示并聚焦，不做"静默无反应"
    var platformUrl = normalizePlatformUrl(urlEl ? urlEl.value : '');
    if (!platformUrl) {
      setLoginError('请先填写平台服务地址（如 http://10.3.71.237:8081），再点登录');
      syncAuthLoginButton();
      if (urlEl) urlEl.focus();
      return;
    }
    // 地址合法即落库，保证登录请求与后续接口使用同一台平台
    savePlatformUrl(platformUrl);
    if (urlEl) urlEl.value = platformUrl;

    var username = usernameEl ? usernameEl.value.trim() : '';
    var password = passwordEl ? passwordEl.value : '';

    if (!username || !password) {
      setLoginError('请输入账号和密码');
      var focusEl = username ? passwordEl : usernameEl;
      if (focusEl) focusEl.focus();
      return;
    }

    // loading 态：按钮禁用 + 文案变化，让点击有即时反馈
    _loginBusy = true;
    setLoginError('');
    var originalText = btn ? btn.textContent : '';
    if (btn) { btn.disabled = true; btn.textContent = '登录中...'; }

    try {
      if (!window.MidsceneAuth || typeof window.MidsceneAuth.login !== 'function') {
        setLoginError('认证模块未加载，请关闭侧边栏后重新打开插件（或在扩展管理页重新加载插件）');
        return;
      }

      var result = await MidsceneAuth.login(username, password);
      if (result && result.success) {
        _authToken = result.token;
        _currentUser = result.user;
        try {
          localStorage.setItem('midscene_auth_token', result.token);
          localStorage.setItem('midscene_auth_username', result.user.username);
          localStorage.removeItem('midscene_project_list');
          localStorage.removeItem('midscene_project_id');
          localStorage.removeItem('midscene_project_name');
        } catch (e) {}
        setLoginError('');
        _state = STATE.PROJECT_SELECT;
        hideAuthOverlay();
        showProjectDialog();
        return;
      }

      var errMsg = (result && result.error) || '登录失败，请稍后重试';
      setLoginError(errMsg);
      // 网络/地址类问题（不通、超时、网关错误、被拒）→ 弹出地址配置，引导修正后自动重试
      if (/网络错误|超时|无法连接|平台响应异常|拒绝访问/.test(errMsg)) {
        openUrlConfigDialog();
      }
    } catch (e) {
      // MidsceneAuth 缺失或内部异常兜底，保证按钮一定恢复可点
      console.error('[STP] 登录异常', e);
      setLoginError('登录异常：' + ((e && e.message) || '未知错误'));
    } finally {
      _loginBusy = false;
      if (btn) { btn.textContent = originalText || '登录'; btn.disabled = false; }
      syncAuthLoginButton();
    }
  }

  // ─── 平台地址配置弹窗（连接失败时引导用户修正地址） ────────
  function openUrlConfigDialog() {
    var overlay = document.getElementById('midscene-urlconfig-overlay');
    if (!overlay) return;
    overlay.classList.add('active');
    var inputEl = document.getElementById('midscene-urlconfig-input');
    if (inputEl) {
      inputEl.value = getPlatformUrl();
      inputEl.focus();
      inputEl.select();
    }
  }

  function closeUrlConfigDialog() {
    var overlay = document.getElementById('midscene-urlconfig-overlay');
    if (overlay) overlay.classList.remove('active');
  }

  function handleUrlConfigSave() {
    var inputEl = document.getElementById('midscene-urlconfig-input');
    if (!inputEl) return;
    // 允许输入 "ip:port" 简写，自动补 http:// 前缀
    var url = normalizePlatformUrl(inputEl.value);
    if (!url) return;

    savePlatformUrl(url);
    closeUrlConfigDialog();
    // 强制同步登录页地址框与按钮状态（用户此时通常正停在登录页）
    hydrateAuthPlatformUrl(true);

    // 修正后自动重试登录（保留账号，密码重填）
    var errorEl = document.getElementById('midscene-auth-error');
    if (errorEl) { errorEl.textContent = '已更新平台地址，正在重试连接...'; errorEl.classList.add('show'); }
    handleLogin();
  }

  // ─── Project dialog ────────────────────────────────────────
  function showProjectDialog() {
    var overlay = document.getElementById('midscene-project-dialog-overlay');
    if (overlay) overlay.classList.add('active');

    var userEl = document.getElementById('midscene-proj-dialog-user');
    if (userEl && _currentUser) {
      userEl.textContent = '当前用户：' + (_currentUser.displayName || _currentUser.username);
    }
    setProjectDialogError('');

    var newInput = document.getElementById('midscene-proj-dialog-new-input');
    if (newInput) newInput.value = '';
    var newWrap = document.getElementById('midscene-proj-dialog-new-wrap');
    if (newWrap) newWrap.style.display = 'none';

    loadProjectDialogProjects();
  }

  function hideProjectDialog() {
    var overlay = document.getElementById('midscene-project-dialog-overlay');
    if (overlay) overlay.classList.remove('active');
  }

  /** 项目弹窗内就地报错（创建项目失败等）；text 为空则清除 */
  function setProjectDialogError(text) {
    var errorEl = document.getElementById('midscene-proj-dialog-error');
    if (!errorEl) return;
    errorEl.textContent = text || '';
    errorEl.classList.toggle('show', !!text);
  }

  async function loadProjectDialogProjects() {
    var selectEl = document.getElementById('midscene-proj-dialog-select');
    var emptyMsg = document.getElementById('midscene-project-empty-msg');

    if (!selectEl) return;

    selectEl.innerHTML = '<option value="">— 请选择项目 —</option>';

    var result = await MidsceneAuth.getProjects(_authToken);
    if (result.success && result.projects.length > 0) {
      if (emptyMsg) emptyMsg.style.display = 'none';

      try { localStorage.setItem('midscene_project_list', JSON.stringify(result.projects)); } catch (e) {}

      result.projects.forEach(function (p) {
        var opt = document.createElement('option');
        opt.value = p.id;
        opt.textContent = p.name;
        selectEl.appendChild(opt);
      });

      try {
        var cachedId = localStorage.getItem('midscene_project_id');
        if (cachedId && result.projects.some(function (p) { return p.id === cachedId; })) {
          selectEl.value = cachedId;
        }
      } catch (e) {}
    } else {
      if (emptyMsg) emptyMsg.style.display = 'block';
    }

    var createOpt = document.createElement('option');
    createOpt.value = '__CREATE_NEW__';
    createOpt.textContent = '创建项目…';
    selectEl.appendChild(createOpt);

    selectEl.onchange = function () {
      setProjectDialogError('');
      var wrap = document.getElementById('midscene-proj-dialog-new-wrap');
      var newInput = document.getElementById('midscene-proj-dialog-new-input');
      if (selectEl.value === '__CREATE_NEW__') {
        if (wrap) { wrap.style.display = 'block'; if (newInput) { newInput.value = ''; newInput.focus(); } }
      } else {
        if (wrap) wrap.style.display = 'none';
        if (newInput) newInput.value = '';
      }
      updateProjectConfirmBtn();
    };

    updateProjectConfirmBtn();
  }

  function updateProjectConfirmBtn() {
    var selectEl = document.getElementById('midscene-proj-dialog-select');
    var confirmBtn = document.getElementById('midscene-proj-dialog-confirm');
    if (!selectEl || !confirmBtn) return;

    var val = selectEl.value;
    var newInput = document.getElementById('midscene-proj-dialog-new-input');
    if (val === '__CREATE_NEW__') {
      confirmBtn.disabled = !(newInput && newInput.value.trim());
    } else {
      confirmBtn.disabled = !val;
    }
  }

  async function handleProjectConfirm() {
    var selectEl = document.getElementById('midscene-proj-dialog-select');
    if (!selectEl) return;

    var val = selectEl.value;
    var projectId, projectName;

    if (val === '__CREATE_NEW__') {
      var newName = document.getElementById('midscene-proj-dialog-new-input').value.trim();
      if (!newName) return;

      var result = await MidsceneAuth.createProject(_authToken, newName);
      if (!result.success) {
        // 原生 alert 会阻塞整个面板且样式与平台不一致：改为弹窗内就地报错
        setProjectDialogError(result.error || '创建项目失败');
        return;
      }
      projectId = result.project.id;
      projectName = result.project.name;
      try {
        var cachedList = JSON.parse(localStorage.getItem('midscene_project_list') || '[]');
        cachedList = cachedList.filter(function (p) { return p.id !== projectId; });
        cachedList.push({ id: projectId, name: projectName });
        localStorage.setItem('midscene_project_list', JSON.stringify(cachedList));
      } catch (e) {}
    } else {
      projectId = val;
      projectName = selectEl.options[selectEl.selectedIndex].text;
    }

    saveProjectToCache(projectId, projectName);
    _state = STATE.READY;
    hideProjectDialog();

    updateToolbarDisplay();
    updateExportBtnState();
  }

  function updateExportBtnState() {
    var btn = document.getElementById('midscene-export-btn');
    var pdBtn = document.getElementById('midscene-page-data-btn');
    if (pdBtn) {
      pdBtn.disabled = _state !== STATE.READY;
      pdBtn.title = _state === STATE.READY
        ? '读取当前页面已填写的表单数据，保存为一条「批量填写」步骤；执行时一次填完这些字段'
        : '请先登录并选择项目';
    }
    if (!btn) return;
    if (_state === STATE.READY) {
      btn.disabled = false;
      btn.title = '导出步骤到「' + getCachedProjectName() + '」';
    } else {
      btn.disabled = true;
      btn.title = '请先登录并选择项目';
    }
  }

  // ─── DOM text localization ─────────────────────────────────
  const translations = {
    'System': '系统',
    'No Code Generation Selected': '未选择代码生成类型',
    'Download as .ts file': '下载为 .ts 文件',
    'Download as .yaml file': '下载为 .yaml 文件',
    'Conflicting extension detected. Please disable the suspicious plugins and refresh the page. Guide:': '检测到扩展冲突。请禁用可疑插件并刷新页面。指南：',
    'Session Not Found': '未找到会话',
    'The requested session could not be found.': '请求的会话未找到。',
    'Selecting': '选择',
    ' means no code will be generated automatically.': ' 表示不会自动生成代码。',
    'To auto-generate': '要自动生成',
    ' set it as the default (click the pin icon on the right).': ' 请将其设置为默认（点击右侧的固定图标）。',
    'When you stop recording, the system will automatically generate code for the default type.': '当您停止录制时，系统将自动为默认类型生成代码。',
    'Welcome to Midscene.js Playground!': '可视化操作平台',
    'This is a panel for experimenting and testing Midscene.js features.': '用自然语言操控网页，自动生成测试用例。',
    'Please enter your instructions in the input box below to start experiencing.': '',
    'Playground': '面板',
    '"What do you want to do?"': '"请输入测试步骤"',
    'Please set up your environment variables before using.': '在开始使用前，请完成模型参数设置。',
    'Model Env Config': '大模型环境配置',
    'The format is KEY=VALUE and separated by new lines.': '格式为KEY=VALUE，并换行新增变量。',
    'These data will be saved ': '数据将',
    'locally in your browser': '本地保存在浏览器中',
    'Verify': '验证模型',
    'Verifying': '验证中...',
    'Save': '保存参数',
    'Generate code': '生成代码',
    'Code Generation': '代码生成'
  };

  function localizeDOM() {
    const walker = document.createTreeWalker(
      document.body,
      NodeFilter.SHOW_TEXT,
      null,
      false
    );
    let node;
    const changes = [];
    while ((node = walker.nextNode())) {
      const text = node.nodeValue;
      if (!text || text.trim().length < 2) continue;
      let modified = text;
      let changed = false;
      for (const [en, zh] of Object.entries(translations)) {
        if (modified.indexOf(en) > -1) {
          modified = modified.split(en).join(zh);
          changed = true;
        }
      }
      if (changed) {
        changes.push({ node, newValue: modified });
      }
    }
    for (const { node, newValue } of changes) {
      node.nodeValue = newValue;
    }
  }

  function hideNavLinks() {
    const links = document.querySelectorAll('a');
    for (const link of links) {
      const href = link.getAttribute('href') || '';
      if (href.indexOf('github.com/web-infra-dev/midscene') > -1 ||
          href.indexOf('midscenejs.com/quick-experience') > -1) {
        link.style.display = 'none';
      }
    }
  }

  // ─── Token restoration on startup ──────────────────────────
  async function tryRestoreAuth() {
    // 未配置平台地址时不猜默认地址发起请求，直接视为未登录（展示登录页让用户先填地址）
    if (!getStoredPlatformUrl()) return false;

    var savedToken, savedUsername;
    try {
      savedToken = localStorage.getItem('midscene_auth_token');
      savedUsername = localStorage.getItem('midscene_auth_username');
    } catch (e) {}

    if (!savedToken) return false;

    var platformUrl = getPlatformUrl();
    try {
      var resp = await fetch(platformUrl + '/api/platform/auth/me', {
        headers: { 'Authorization': 'Bearer ' + savedToken }
      });
      if (!resp.ok) {
        clearAuthData();
        return false;
      }
      var user = await resp.json();
      _authToken = savedToken;
      _currentUser = user;
      return true;
    } catch (e) {
      _authToken = savedToken;
      try {
        _currentUser = { username: savedUsername || '未知' };
      } catch (e2) {}
      return true;
    }
  }

  // ─── Initialize ────────────────────────────────────────────
  function init() {
    tryRestoreAuth().then(function (restored) {
      if (restored) {
        hideAuthOverlay();
        MidsceneAuth.getProjects(_authToken).then(function (res) {
          if (res.success && res.projects.length > 0) {
            try { localStorage.setItem('midscene_project_list', JSON.stringify(res.projects)); } catch (e) {}
            var currentId = localStorage.getItem('midscene_project_id');
            if (currentId && !res.projects.some(function (p) { return p.id === currentId; })) {
              localStorage.removeItem('midscene_project_id');
              localStorage.removeItem('midscene_project_name');
            }
          }
        }).catch(function () {});
        try {
          var cachedProjectId = localStorage.getItem('midscene_project_id');
          if (cachedProjectId) {
            _state = STATE.READY;
            updateToolbarDisplay();
          } else {
            _state = STATE.PROJECT_SELECT;
            showProjectDialog();
          }
        } catch (e) {
          _state = STATE.PROJECT_SELECT;
          showProjectDialog();
        }
      } else {
        _state = STATE.UNAUTHENTICATED;
      }
      updateExportBtnState();
    });

    // 防重复绑定辅助：同一元素同一事件只绑定一次（waitForElements 会被多次调用）
    function bindOnce(el, mark, event, handler) {
      if (!el) return;
      if (el.dataset && el.dataset[mark] === '1') return;
      if (el.dataset) el.dataset[mark] = '1';
      el.addEventListener(event, handler);
    }

    const waitForElements = () => {
      const btn = document.getElementById('midscene-export-btn');
      const closeBtns = document.querySelectorAll('#midscene-modal-close, #midscene-modal-close-btn');
      const copyBtn = document.getElementById('midscene-modal-copy-btn');
      const clearHistoryBtn = document.getElementById('midscene-clear-btn');

      bindOnce(btn, 'stpExport', 'click', handleExport);
      closeBtns.forEach(function(el) {
        bindOnce(el, 'stpClose', 'click', hideModal);
      });
      bindOnce(copyBtn, 'stpCopy', 'click', handleCopy);
      bindOnce(clearHistoryBtn, 'stpClear', 'click', handleClearHistory);

      const overlay = document.getElementById('midscene-modal-overlay');
      bindOnce(overlay, 'stpOverlay', 'click', function (e) {
        if (e.target === this) hideModal();
      });

      // document 级事件用全局标记防重复
      if (!window.__stpKeydownBound) {
        window.__stpKeydownBound = true;
        document.addEventListener('keydown', function (e) {
          if (e.key === 'Escape') {
            // 确认弹窗层级最高：它开着时 Esc 只关它，不连带关掉下面的弹窗
            if (document.getElementById('midscene-confirm-overlay').classList.contains('active')) {
              closeConfirm(false);
              return;
            }
            var modalActive = document.getElementById('midscene-modal-overlay').classList.contains('active');
            if (modalActive) hideModal();
            var pdActive = document.getElementById('midscene-page-data-overlay').classList.contains('active');
            if (pdActive) closePageDataDialog();
            var urlActive = document.getElementById('midscene-urlconfig-overlay').classList.contains('active');
            if (urlActive) closeUrlConfigDialog();
          }
        });
      }

      // 确认弹窗事件（确定 / 取消 / 关闭 / 点遮罩）
      bindOnce(document.getElementById('midscene-confirm-ok'), 'stpConfirmOk', 'click', function () { closeConfirm(true); });
      bindOnce(document.getElementById('midscene-confirm-cancel'), 'stpConfirmCancel', 'click', function () { closeConfirm(false); });
      bindOnce(document.getElementById('midscene-confirm-close'), 'stpConfirmClose', 'click', function () { closeConfirm(false); });
      bindOnce(document.getElementById('midscene-confirm-overlay'), 'stpConfirmOverlay', 'click', function (e) {
        if (e.target === this) closeConfirm(false);
      });

      // 弹窗右上角关闭 = 取消（登录遮罩是阻断式的，没有关闭按钮）
      bindOnce(document.getElementById('midscene-urlconfig-close'), 'stpUrlClose', 'click', closeUrlConfigDialog);
      bindOnce(document.getElementById('midscene-proj-dialog-close'), 'stpProjClose', 'click', function () {
        hideProjectDialog();
        showAuthOverlay();
      });

      // Logout button
      bindOnce(document.getElementById('midscene-logout-btn'), 'stpLogout', 'click', handleLogout);

      // 批量填写数据：工具栏入口 + 弹窗内各按钮（JSON 在保存时自动应用，不再单独提供「应用 JSON」）
      bindOnce(document.getElementById('midscene-environment-select'), 'stpEnvSelect', 'change', function () { syncEnvironmentVisibility(); });
      bindOnce(document.getElementById('midscene-advanced-toggle'), 'stpAdvancedToggle', 'click', function () {
        setAdvancedOpen(this.getAttribute('aria-expanded') !== 'true');
      });
      bindOnce(document.getElementById('midscene-page-data-btn'), 'stpPdOpen', 'click', function () { openPageDataDialog(); });
      bindOnce(document.getElementById('midscene-pd-close'), 'stpPdClose', 'click', closePageDataDialog);
      bindOnce(document.getElementById('midscene-pd-cancel'), 'stpPdCancel', 'click', closePageDataDialog);
      bindOnce(document.getElementById('midscene-pd-save'), 'stpPdSave', 'click', savePageDataEntry);
      bindOnce(document.getElementById('midscene-pd-read'), 'stpPdRead', 'click', function () {
        readCurrentPageFields(function (res) {
          if (!res.ok) { pdSetError(res.error || '读取页面表单失败'); return; }
          var nsEl = pdEl('midscene-pd-namespace');
          if (res.url && nsEl && !_pdEditId) nsEl.value = pdNamespaceFromUrl(res.url);
          var used = {};
          readPageDataRows().forEach(function (r) { used[r.varName] = true; });
          res.fields.forEach(function (f) {
            addPageDataRow({ name: f.name, type: f.type, value: f.value, varName: pdUniqueVarName(pdKey(f.name, 'field'), used) });
          });
          pdSetError(res.fields.length ? '' : '当前页面没有读取到已填写的表单字段，可手动添加');
        });
      });
      bindOnce(document.getElementById('midscene-pd-add'), 'stpPdAdd', 'click', function () { addPageDataRow(); });
      bindOnce(document.getElementById('midscene-pd-json'), 'stpPdJson', 'input', function () { this.dataset.editing = '1'; });
      bindOnce(document.getElementById('midscene-pd-namespace'), 'stpPdNs', 'input', updatePageDataJson);
      bindOnce(document.getElementById('midscene-page-data-overlay'), 'stpPdOverlay', 'click', function (e) {
        if (e.target === this) closePageDataDialog();
      });

      // 平台地址配置弹窗事件
      bindOnce(document.getElementById('midscene-urlconfig-save'), 'stpUrlSave', 'click', handleUrlConfigSave);
      bindOnce(document.getElementById('midscene-urlconfig-cancel'), 'stpUrlCancel', 'click', closeUrlConfigDialog);
      bindOnce(document.getElementById('midscene-urlconfig-overlay'), 'stpUrlOverlay', 'click', function (e) {
        if (e.target === this) closeUrlConfigDialog();
      });
      var urlConfigInput = document.getElementById('midscene-urlconfig-input');
      bindOnce(urlConfigInput, 'stpUrlInput', 'keydown', function (e) {
        if (e.key === 'Enter') handleUrlConfigSave();
      });

      // Auth overlay events
      var authUrlInput = document.getElementById('midscene-auth-platform-url');
      bindOnce(authUrlInput, 'stpAuthUrlInput', 'input', syncAuthLoginButton);
      bindOnce(authUrlInput, 'stpAuthUrlBlur', 'blur', function () {
        var normalized = normalizePlatformUrl(this.value);
        if (normalized) this.value = normalized;
        syncAuthLoginButton();
      });
      hydrateAuthPlatformUrl();
      bindOnce(document.getElementById('midscene-auth-login-btn'), 'stpLogin', 'click', handleLogin);
      bindOnce(document.getElementById('midscene-auth-password'), 'stpAuthKey', 'keydown', function (e) {
        if (e.key === 'Enter') handleLogin();
      });

      // Project dialog events
      bindOnce(document.getElementById('midscene-proj-dialog-confirm'), 'stpProjConfirm', 'click', handleProjectConfirm);
      bindOnce(document.getElementById('midscene-proj-dialog-cancel'), 'stpProjCancel', 'click', function () {
        hideProjectDialog();
        showAuthOverlay();
      });
      var newProjInput = document.getElementById('midscene-proj-dialog-new-input');
      bindOnce(newProjInput, 'stpNewProjInput', 'input', updateProjectConfirmBtn);
      bindOnce(newProjInput, 'stpNewProjKey', 'keydown', function (e) {
        if (e.key === 'Enter') handleProjectConfirm();
      });

      // Localize DOM and hide nav links
      localizeDOM();
      hideNavLinks();
    };

    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', waitForElements);
    } else {
      waitForElements();
    }

    setTimeout(waitForElements, 500);
    setTimeout(waitForElements, 1500);
    setTimeout(waitForElements, 3000);

    // 初始化当前页面 URL（供步骤日志记录使用）
    refreshPageUrl();

    var observer = new MutationObserver(function() {
      localizeDOM();
      hideNavLinks();
      onDomMutation();
    });
    observer.observe(document.body, {
      childList: true,
      subtree: true,
      characterData: true
    });
  }

  init();
})();
