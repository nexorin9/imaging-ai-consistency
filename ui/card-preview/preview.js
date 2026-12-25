/* 卡片预览校验页 · 渲染
 *
 * 只做两件事：
 *   1. 把样例 payload 按群卡片结构渲染出来（头部 / 计数格 / 分歧行 / 底栏）；
 *   2. 切换七态（默认 / 悬停 / 按下 / 焦点可见 / 禁用 / 加载 / 空态 / 错态）。
 *
 * 不连业务逻辑：按钮不发消息、不调接口。正式出站客户端由「评估卡 payload」任务实现，
 * 按钮回调由「IM 按钮回调服务」任务实现。样例 payload 换成真实 payload 时，
 * 渲染逻辑不需要改动 —— 字段结构一致。
 */
(function () {
  'use strict';

  var SVG_NS = 'http://www.w3.org/2000/svg';
  var MAX_ROWS = 5;

  var STATE_NOTES = {
    default: '默认态：首屏即评估卡 —— 计数格在卡头，分歧行在正文，底栏只有一个主操作「确认」。',
    hover: '悬停态：分歧行底色转浅主色底，主按钮转深主色。核对悬停不换行、不跳位。',
    pressed: '按下态：主按钮下移 1px、阴影收紧。核对按下有反馈，整卡不位移。',
    focus: '焦点可见态：主按钮出现 2px 主色焦点环。核对键盘 Tab 能看见焦点位置。',
    disabled: '禁用态：按钮灰化不可点、分歧行降不透明度 —— 没有回执号前不允许写回。',
    loading: '加载态：正文换骨架，底栏按钮禁用并写明正在做什么。核对超过 400ms 有反馈。',
    empty: '空态：本批未取到可对拍的检查。核对空态给下一步动作，不给一张空白页。',
    error: '错态：PACS 检索失败。核对错误码与处置建议同时出现，并写明已取到部分的去向。'
  };

  var payload = JSON.parse(document.getElementById('sample-payload').textContent);
  var realPayloads = window.REAL_PAYLOADS || {};
  var activeVariant = 'assessment';
  if (realPayloads.assessment) {
    payload = realPayloads.assessment;
  }
  var stage = document.getElementById('stage');
  var cardHost = document.getElementById('card');
  var noteHost = document.getElementById('state-note');
  var hintHost = document.getElementById('action-hint');
  var payloadOut = document.getElementById('payload-json');
  var copyBtn = document.getElementById('copy-payload');

  function el(tag, className, text) {
    var node = document.createElement(tag);
    if (className) {
      node.className = className;
    }
    if (text !== undefined && text !== null) {
      node.textContent = String(text);
    }
    return node;
  }

  function icon(name, extraClass) {
    var svg = document.createElementNS(SVG_NS, 'svg');
    svg.setAttribute('class', extraClass ? 'icon ' + extraClass : 'icon');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    var use = document.createElementNS(SVG_NS, 'use');
    use.setAttribute('href', '#' + name);
    svg.appendChild(use);
    return svg;
  }

  function button(className, iconName, label, onClick) {
    var btn = document.createElement('button');
    btn.type = 'button';
    btn.className = className;
    btn.appendChild(icon(iconName));
    btn.appendChild(el('span', null, label));
    btn.addEventListener('click', onClick || function () {
      hintHost.textContent =
        '预览页不接业务逻辑：按钮回调与台账写回分别由「IM 按钮回调服务」「台账写回客户端」任务实现。';
    });
    return btn;
  }

  /* ---------- 卡头 ---------- */

  function renderHeader() {
    var header = el('div', 'card-header');
    var title = el('h2', 'card-title');
    title.appendChild(icon('ic-layers'));
    title.appendChild(el('span', null, payload.card.header.title.content));
    header.appendChild(title);

    var meta = el('p', 'card-meta');
    if (payload.content.batch_id) {
      meta.appendChild(el('span', 'mono', '批次号 ' + payload.content.batch_id));
    }
    if (payload.content.model_name) {
      meta.appendChild(el('span', 'mono',
        '模型 ' + payload.content.model_name + ' ' + payload.content.model_version));
    }
    if (payload.content.planned_exams !== undefined) {
      meta.appendChild(el('span', null,
        '计划抽查 ' + payload.content.planned_exams + ' 例 · 对拍结论 '
        + payload.content.verdict_rows + ' 条'));
    } else if (payload.content.date) {
      meta.appendChild(el('span', null, '日期 ' + payload.content.date));
    } else if (payload.content.variant) {
      meta.appendChild(el('span', null, '卡片类型 ' + payload.content.variant));
    }
    header.appendChild(meta);
    return header;
  }

  /* ---------- 计数格 ---------- */

  function renderCounts() {
    var box = el('div', 'card-counts');
    payload.content.counts.forEach(function (c) {
      var tile = el('div', 'count-tile');
      var head = el('div', 'count-head ' + c.verdict_class);
      head.appendChild(icon(c.icon, 'icon--sm'));
      head.appendChild(el('span', null, c.label));
      tile.appendChild(head);
      tile.appendChild(el('div', 'count-value ' + c.verdict_class, c.value));
      box.appendChild(tile);
    });
    return box;
  }

  /* ---------- 提示行 ---------- */

  function renderNotice() {
    var parts = [];
    if (payload.content.rejected > 0) {
      parts.push('另有拒判 ' + payload.content.rejected + ' 条（算不了，不计入分母）');
    }
    if (payload.content.total_discrepancies > MAX_ROWS) {
      parts.push('另有 ' + (payload.content.total_discrepancies - MAX_ROWS) + ' 条，见评估表');
    }
    var box = el('div', 'card-notice');
    box.appendChild(icon('ic-info', 'icon--sm'));
    box.appendChild(el('span', null, parts.join('；') || '本批无待处理分歧'));
    return box;
  }

  /* ---------- 分歧行 ---------- */

  function renderEvidence(kind, text, source, line, mono) {
    var block = el('div', 'evidence');
    var where = source ? source + ' 第 ' + line + ' 行' : '未取到';
    block.appendChild(el('div', 'evidence-label', kind + ' · ' + where));
    var missing = kind === 'AI 标注'
      ? '厂商标注里没有对应条目'
      : '报告未提及本次检查';
    var body = el('p', 'evidence-text' + (mono ? ' is-mono' : '') + (text ? '' : ' is-missing'),
      text || missing);
    block.appendChild(body);
    return block;
  }

  function renderRow(row) {
    var box = el('div', 'diff-row');

    var head = el('div', 'diff-head');
    head.appendChild(el('span', 'diff-exam mono', row.exam_no || '—'));

    var badge = el('span', 'verdict-badge ' + row.verdict_class);
    badge.appendChild(icon(row.icon, 'icon--sm'));
    badge.appendChild(el('span', null, row.verdict));
    head.appendChild(badge);

    if (row.diff_fields && row.diff_fields.length) {
      head.appendChild(el('span', 'diff-fields', '差在：' + row.diff_fields.join('、')));
    }
    if (row.reason_code) {
      head.appendChild(el('span', 'diff-code mono', row.reason_code));
    }
    box.appendChild(head);

    box.appendChild(renderEvidence('AI 标注', row.ai_evidence, row.ai_source, row.ai_line, true));
    box.appendChild(renderEvidence('报告', row.report_evidence, row.report_source, row.report_line, false));
    return box;
  }

  function renderRows() {
    var box = el('div', 'card-rows');
    payload.content.discrepancies.slice(0, MAX_ROWS).forEach(function (row) {
      box.appendChild(renderRow(row));
    });
    return box;
  }

  /* ---------- 底栏 ---------- */

  function renderFooter(disabled, confirmLabel) {
    var footer = el('div', 'card-footer');
    var confirm = button('btn btn-primary', 'ic-check', confirmLabel || '确认');
    var revise = button('btn btn-secondary', 'ic-pen', '改判');
    var download = button('btn-link', 'ic-download', '下载评估表');
    if (disabled) {
      confirm.disabled = true;
      revise.disabled = true;
      download.disabled = true;
    }
    footer.appendChild(confirm);
    footer.appendChild(revise);
    footer.appendChild(download);
    return footer;
  }

  /* ---------- 加载 / 空态 / 错态 ---------- */

  function renderLoading() {
    var box = el('div', 'card-skeleton');
    var note = el('div', 'loading-note');
    note.appendChild(icon('ic-refresh', 'icon--sm'));
    note.appendChild(el('span', null, '正在取回本批检查与标注…'));
    box.appendChild(note);
    for (var i = 0; i < 3; i++) {
      var card = el('div', 'skeleton-card');
      card.appendChild(el('div', 'skeleton-bar skeleton-bar--short'));
      card.appendChild(el('div', 'skeleton-bar skeleton-bar--full'));
      card.appendChild(el('div', 'skeleton-bar skeleton-bar--mid'));
      box.appendChild(card);
    }
    return box;
  }

  function renderEmpty() {
    var panel = el('div', 'state-panel is-empty');
    var iconBox = el('div', 'state-panel-icon');
    iconBox.appendChild(icon('ic-inbox', 'icon--lg'));
    panel.appendChild(iconBox);
    panel.appendChild(el('p', 'state-panel-title', '本批未取到可对拍的检查'));
    panel.appendChild(el('p', 'state-panel-desc',
      '抽查条件可能超出本院归档范围，或本批检查还没出报告。请先核对抽查条件与归档时间窗。'));
    panel.appendChild(button('btn btn-secondary', 'ic-refresh', '重新取数'));
    return panel;
  }

  function renderError() {
    var panel = el('div', 'state-panel is-error');
    var iconBox = el('div', 'state-panel-icon');
    iconBox.appendChild(icon('ic-alert-triangle', 'icon--lg'));
    panel.appendChild(iconBox);
    panel.appendChild(el('p', 'state-panel-title', 'PACS 检索失败，请按错误码找信息科'));
    panel.appendChild(el('p', 'state-panel-code', 'PACS_TIMEOUT'));
    panel.appendChild(el('p', 'state-panel-desc',
      '处置建议：信息科查 PACS 接口连通性与超时配置；重试仍失败则改走 C-FIND 通道。'));
    panel.appendChild(el('p', 'state-panel-desc',
      '本批已取到的部分结论保留，未取到的检查单列为「未取数」，不计入不一致。'));
    panel.appendChild(button('btn btn-secondary', 'ic-refresh', '重试本批取数'));
    return panel;
  }

  /* ---------- 三变体真实 payload 正文 ---------- */

  function renderVariantBody() {
    var box = el('div', 'card-rows');
    var panel = el('div', 'state-panel');
    panel.appendChild(el('p', 'state-panel-title', payload.card.header.title.content));
    panel.appendChild(el('p', 'state-panel-desc', payload.content.body || ''));
    if (payload.content.advice) {
      panel.appendChild(el('p', 'state-panel-code', payload.content.error_code + ' · ' + payload.content.owner));
      panel.appendChild(el('p', 'state-panel-desc', payload.content.advice));
    }
    if (payload.content.scope_summary) {
      panel.appendChild(el('p', 'state-panel-code', '抽查范围：' + payload.content.scope_summary));
    }
    box.appendChild(panel);
    return box;
  }

  /* ---------- 组装 ---------- */

  function renderCard(state) {
    cardHost.textContent = '';
    var card = el('div', 'card');
    card.appendChild(renderHeader());

    if (activeVariant !== 'assessment') {
      card.appendChild(renderVariantBody());
      card.appendChild(renderFooter(false, '确认'));
      cardHost.appendChild(card);
      return;
    }

    if (state === 'loading') {
      card.appendChild(renderLoading());
      card.appendChild(renderFooter(true, '确认中…'));
    } else if (state === 'empty') {
      card.appendChild(renderEmpty());
      card.appendChild(renderFooter(true, '确认'));
    } else if (state === 'error') {
      card.appendChild(renderError());
      card.appendChild(renderFooter(true, '确认'));
    } else {
      card.appendChild(renderCounts());
      card.appendChild(renderNotice());
      card.appendChild(renderRows());
      card.appendChild(renderFooter(state === 'disabled', '确认'));
    }
    cardHost.appendChild(card);
  }

  function setState(state) {
    stage.setAttribute('data-state', state);
    renderCard(state);
    noteHost.textContent = STATE_NOTES[state] || '';
    hintHost.textContent = '';
    Array.prototype.forEach.call(radios, function (radio) {
      radio.checked = radio.value === state;
    });
  }

  var radios = document.querySelectorAll('input[name="card-state"]');
  Array.prototype.forEach.call(radios, function (radio) {
    radio.addEventListener('change', function () {
      if (radio.checked) {
        setState(radio.value);
      }
    });
  });

  var variantRadios = document.querySelectorAll('input[name="card-variant"]');
  function setVariant(variant) {
    if (!realPayloads[variant]) {
      return;
    }
    activeVariant = variant;
    payload = realPayloads[variant];
    payloadOut.textContent = JSON.stringify(payload, null, 2);
    renderCard(stage.getAttribute('data-state'));
    Array.prototype.forEach.call(variantRadios, function (radio) {
      radio.checked = radio.value === variant;
    });
  }

  Array.prototype.forEach.call(variantRadios, function (radio) {
    radio.addEventListener('change', function () {
      if (radio.checked) {
        setVariant(radio.value);
      }
    });
  });

  var wantedVariant = new URLSearchParams(window.location.search).get('variant');
  if (wantedVariant && realPayloads[wantedVariant]) {
    setVariant(wantedVariant);
  }

  copyBtn.addEventListener('click', function () {
    var text = JSON.stringify(payload, null, 2);
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(
        function () {
          hintHost.textContent = 'payload JSON 已复制到剪贴板。';
        },
        function () {
          hintHost.textContent = '浏览器拒绝了剪贴板写入，请手动从下方 payload 面板复制。';
        }
      );
    } else {
      hintHost.textContent = '当前环境不支持剪贴板 API，请手动从下方 payload 面板复制。';
    }
  });

  payloadOut.textContent = JSON.stringify(payload, null, 2);

  /* 深链：?state=error 可直接落到某一态，便于截图取证与评审复现 */
  var wanted = new URLSearchParams(window.location.search).get('state');
  setState(STATE_NOTES[wanted] ? wanted : 'default');
})();
