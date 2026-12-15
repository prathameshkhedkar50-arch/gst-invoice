/**
 * GST Invoice Processor - app.js (single file, plain JS, no build step)
 * Sections: 1 Core  2 Products  3 New Bill  4 Bills list  5 Reports  6 Scan  7 Init
 */
(function () {
  'use strict';

  /* ------------------------------------------------------------------ */
  /* 1. CORE                                                             */
  /* ------------------------------------------------------------------ */

  const state = {
    shopName: '',
    shopStateCode: '',
    defaultGstRate: 18,
    productFields: [],
    billFields: [],
    products: [],
    lineSeq: 0,
    userEmail: '',
    currentTab: 'products'
  };

  const STATES = [
    ['01', 'Jammu & Kashmir'], ['02', 'Himachal Pradesh'], ['03', 'Punjab'], ['04', 'Chandigarh'],
    ['05', 'Uttarakhand'], ['06', 'Haryana'], ['07', 'Delhi'], ['08', 'Rajasthan'],
    ['09', 'Uttar Pradesh'], ['10', 'Bihar'], ['11', 'Sikkim'], ['12', 'Arunachal Pradesh'],
    ['13', 'Nagaland'], ['14', 'Manipur'], ['15', 'Mizoram'], ['16', 'Tripura'],
    ['17', 'Meghalaya'], ['18', 'Assam'], ['19', 'West Bengal'], ['20', 'Jharkhand'],
    ['21', 'Odisha'], ['22', 'Chhattisgarh'], ['23', 'Madhya Pradesh'], ['24', 'Gujarat'],
    ['26', 'Dadra & Nagar Haveli and Daman & Diu'], ['27', 'Maharashtra'], ['29', 'Karnataka'],
    ['30', 'Goa'], ['31', 'Lakshadweep'], ['32', 'Kerala'], ['33', 'Tamil Nadu'],
    ['34', 'Puducherry'], ['35', 'Andaman & Nicobar Islands'], ['36', 'Telangana'],
    ['37', 'Andhra Pradesh'], ['38', 'Ladakh'], ['97', 'Other Territory']
  ];

  // Official 15-character GSTIN format
  const GSTIN_RE = /^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$/;

  const $ = function (id) { return document.getElementById(id); };

  function esc(value) {
    return String(value === null || value === undefined ? '' : value)
      .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
  }

  function num(value) {
    const n = parseFloat(value);
    return isNaN(n) ? 0 : n;
  }

  function round2(n) {
    return Math.round((n + Number.EPSILON) * 100) / 100;
  }

  function money(n) {
    return (n === null || n === undefined || n === '') ? '' : num(n).toFixed(2);
  }

  function todayStr() {
    const d = new Date();
    const m = String(d.getMonth() + 1).padStart(2, '0');
    const day = String(d.getDate()).padStart(2, '0');
    return d.getFullYear() + '-' + m + '-' + day;
  }

  /** Small floating message (does NOT replace page content). */
  function toast(message, type) {
    let area = $('toast-area');
    if (!area) {
      area = document.createElement('div');
      area.id = 'toast-area';
      area.style.cssText = 'position:fixed;top:12px;right:12px;z-index:2000;max-width:360px;';
      document.body.appendChild(area);
    }
    const el = document.createElement('div');
    el.className = 'alert alert-' + (type || 'info') + ' shadow-sm mb-2';
    el.textContent = message;
    area.appendChild(el);
    setTimeout(function () { el.remove(); }, 4500);
  }

  function fatal(message) {
    const app = $('app-content');
    if (app) app.style.display = 'none';
    let box = $('fatal-error');
    if (!box) {
      box = document.createElement('div');
      box.id = 'fatal-error';
      box.className = 'container mt-5';
      document.body.appendChild(box);
    }
    box.innerHTML = '<div class="alert alert-danger">' + esc(message) + '</div>';
  }

  async function errorText(res) {
    let text = '';
    try { text = await res.text(); } catch (e) { /* ignore */ }
    if (!text) return 'Request failed (' + res.status + ')';
    let msg = text;
    for (let i = 0; i < 3; i++) {
      try {
        const j = JSON.parse(msg);
        if (j && typeof j === 'object') {
          msg = j.error || j.message || msg;
        } else if (typeof j === 'string') {
          msg = j;
        } else { break; }
      } catch (e) { break; }
    }
    return typeof msg === 'string' ? msg : String(msg);
  }

  /** Authenticated fetch using the session cookie. Returns parsed JSON (or text / null). */
  async function api(path, options) {
    const opts = options || {};
    const headers = new Headers(opts.headers || {});
    if (opts.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json');
    const res = await fetch(path, Object.assign({}, opts, { headers: headers, credentials: 'same-origin' }));
    if (res.status === 401) {
      window.location.href = '/admin-login.html';
      throw new Error('Unauthorized');
    }
    if (!res.ok) throw new Error(await errorText(res));
    if (res.status === 204) return null;
    const ct = res.headers.get('content-type') || '';
    return ct.indexOf('json') >= 0 ? res.json() : res.text();
  }

  /** Download a PDF (the session cookie is sent automatically). */
  async function downloadPdf(billId, invoiceNo) {
    try {
      const res = await fetch('/api/bills/' + billId + '/pdf', { credentials: 'same-origin' });
      if (res.status === 401) { window.location.href = '/admin-login.html'; return; }
      if (!res.ok) throw new Error(await errorText(res));
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = String(invoiceNo || ('invoice-' + billId)).replace(/[\\/:*?"<>|]/g, '-') + '.pdf';
      document.body.appendChild(a);
      a.click();
      a.remove();
      setTimeout(function () { URL.revokeObjectURL(url); }, 2000);
    } catch (e) {
      toast('PDF download failed: ' + e.message, 'danger');
    }
  }

  /** Render dynamic inputs from a field config list. prefix keeps ids unique per form. */
  function renderFields(container, fields, values, prefix) {
    container.innerHTML = '';
    (fields || []).forEach(function (f) {
      const id = prefix + f.key;
      const wrap = document.createElement('div');
      wrap.className = 'mb-3';
      const label = document.createElement('label');
      label.className = 'form-label';
      label.htmlFor = id;
      label.textContent = (f.label || f.key) + (f.required ? ' *' : '');
      wrap.appendChild(label);

      let input;
      if (f.type === 'select') {
        input = document.createElement('select');
        input.className = 'form-select';
        const blank = document.createElement('option');
        blank.value = '';
        blank.textContent = '-- select --';
        input.appendChild(blank);
        (f.options || []).forEach(function (o) {
          const opt = document.createElement('option');
          opt.value = o;
          opt.textContent = o;
          input.appendChild(opt);
        });
      } else {
        input = document.createElement('input');
        input.className = 'form-control';
        input.type = (f.type === 'number' || f.type === 'date') ? f.type : 'text';
        if (f.type === 'number') input.step = 'any';
      }
      input.id = id;
      if (values && values[f.key] !== undefined && values[f.key] !== null) input.value = values[f.key];
      wrap.appendChild(input);
      container.appendChild(wrap);
    });
  }

  /** Read dynamic inputs. Returns {values, missing[]}. */
  function gatherFields(fields, prefix) {
    const values = {};
    const missing = [];
    (fields || []).forEach(function (f) {
      const input = $(prefix + f.key);
      if (!input) return;
      let v = input.value.trim();
      if (v === '') {
        if (f.required) missing.push(f.label || f.key);
        return;
      }
      if (f.type === 'number') {
        v = parseFloat(v);
        if (isNaN(v)) return;
      }
      values[f.key] = v;
    });
    return { values: values, missing: missing };
  }

  /* ------------------------------------------------------------------ */
  /* 2. PRODUCTS                                                         */
  /* ------------------------------------------------------------------ */

  async function loadProducts(search) {
    try {
      const url = search ? '/api/products?search=' + encodeURIComponent(search) : '/api/products';
      const list = await api(url);
      state.products = Array.isArray(list) ? list : [];
      renderProductsTable();
      refreshProductSelects();
    } catch (e) {
      if (e.message !== 'Unauthorized') toast('Could not load products: ' + e.message, 'danger');
    }
  }

  function renderProductsTable() {
    const tbody = document.querySelector('#products-table tbody');
    const emptyState = $('products-empty');
    if (!tbody) return;
    if (state.products.length === 0) {
      tbody.innerHTML = '';
      if (emptyState) emptyState.classList.remove('d-none');
      return;
    }
    if (emptyState) emptyState.classList.add('d-none');
    tbody.innerHTML = state.products.map(function (p) {
      return '<tr>' +
        '<td>' + esc(p.id) + '</td>' +
        '<td>' + esc(p.name) + '</td>' +
        '<td>' + esc(p.description) + '</td>' +
        '<td>' + money(p.price) + '</td>' +
        '<td>' + esc(p.hsnCode) + '</td>' +
        '<td>' + esc(p.unit) + '</td>' +
        '<td class="text-end">' +
        '<button type="button" class="btn btn-icon btn-outline-primary me-1" data-action="edit-product" data-id="' + esc(p.id) + '" title="Edit"><i class="bi bi-pencil"></i></button>' +
        '<button type="button" class="btn btn-icon btn-outline-danger" data-action="delete-product" data-id="' + esc(p.id) + '" title="Delete"><i class="bi bi-trash"></i></button>' +
        '</td></tr>';
    }).join('');
  }

  /** The product form may not have a GST rate input yet; add it if missing. */
  function ensureGstRateInput() {
    if ($('product-gstrate')) return;
    const anchor = $('dynamic-fields-container');
    if (!anchor || !anchor.parentNode) return;
    const div = document.createElement('div');
    div.className = 'mb-3';
    div.innerHTML = '<label for="product-gstrate" class="form-label">GST Rate (%)</label>' +
      '<input type="number" class="form-control" id="product-gstrate" min="0" max="100" step="0.01" value="18">';
    anchor.parentNode.insertBefore(div, anchor);
  }

  function showProductModal() {
    bootstrap.Modal.getOrCreateInstance($('productModal')).show();
  }

  function openAddProduct() {
    $('productForm').reset();
    ensureGstRateInput();
    $('product-gstrate').value = state.defaultGstRate;
    $('productModalLabel').textContent = 'Add Product';
    $('btn-save-product').dataset.productId = '';
    renderFields($('dynamic-fields-container'), state.productFields, null, 'pf-');
    showProductModal();
  }

  function openEditProduct(id) {
    const p = state.products.find(function (x) { return String(x.id) === String(id); });
    if (!p) { toast('Product not found', 'danger'); return; }
    $('productForm').reset();
    ensureGstRateInput();
    $('product-name').value = p.name || '';
    $('product-description').value = p.description || '';
    $('product-price').value = (p.price !== null && p.price !== undefined) ? p.price : '';
    $('product-hsn').value = p.hsnCode || '';
    $('product-unit').value = p.unit || '';
    $('product-gstrate').value = (p.gstRate !== null && p.gstRate !== undefined) ? p.gstRate : state.defaultGstRate;
    $('productModalLabel').textContent = 'Edit Product';
    $('btn-save-product').dataset.productId = p.id;
    renderFields($('dynamic-fields-container'), state.productFields, p.customFields, 'pf-');
    showProductModal();
  }

  async function saveProduct() {
    const btn = $('btn-save-product');
    const productId = btn.dataset.productId;
    const isUpdate = !!productId;
    const g = gatherFields(state.productFields, 'pf-');

    const body = {
      name: $('product-name').value.trim(),
      description: $('product-description').value.trim(),
      price: parseFloat($('product-price').value),
      hsnCode: $('product-hsn').value.trim(),
      unit: $('product-unit').value.trim(),
      gstRate: num($('product-gstrate').value),
      customFields: g.values,
      active: true
    };

    if (!body.name || !body.hsnCode || !body.unit || isNaN(body.price) || body.price < 0) {
      toast('Please fill name, HSN, unit and a valid price.', 'warning');
      return;
    }
    if (body.gstRate < 0 || body.gstRate > 100) {
      toast('GST rate must be between 0 and 100.', 'warning');
      return;
    }
    if (g.missing.length) {
      toast('Required: ' + g.missing.join(', '), 'warning');
      return;
    }

    btn.disabled = true;
    try {
      await api(isUpdate ? '/api/products/' + productId : '/api/products', {
        method: isUpdate ? 'PUT' : 'POST',
        body: JSON.stringify(body)
      });
      bootstrap.Modal.getOrCreateInstance($('productModal')).hide();
      toast(isUpdate ? 'Product updated' : 'Product added', 'success');
      await loadProducts($('product-search') ? $('product-search').value.trim() : '');
    } catch (e) {
      if (e.message !== 'Unauthorized') toast(e.message, 'danger');
    } finally {
      btn.disabled = false;
    }
  }

  async function deleteProduct(id) {
    if (!confirm('Delete this product?')) return;
    try {
      await api('/api/products/' + id, { method: 'DELETE' });
      toast('Product deleted', 'success');
      await loadProducts($('product-search') ? $('product-search').value.trim() : '');
    } catch (e) {
      if (e.message !== 'Unauthorized') toast(e.message, 'danger');
    }
  }

  /* ------------------------------------------------------------------ */
  /* 3. NEW BILL                                                         */
  /* ------------------------------------------------------------------ */

  const ONES = ['', 'One', 'Two', 'Three', 'Four', 'Five', 'Six', 'Seven', 'Eight', 'Nine', 'Ten',
    'Eleven', 'Twelve', 'Thirteen', 'Fourteen', 'Fifteen', 'Sixteen', 'Seventeen', 'Eighteen', 'Nineteen'];
  const TENS = ['', '', 'Twenty', 'Thirty', 'Forty', 'Fifty', 'Sixty', 'Seventy', 'Eighty', 'Ninety'];

  function below1000(n) {
    let s = '';
    if (n >= 100) {
      s += ONES[Math.floor(n / 100)] + ' Hundred';
      n = n % 100;
      if (n > 0) s += ' ';
    }
    if (n >= 20) {
      s += TENS[Math.floor(n / 10)];
      if (n % 10 > 0) s += ' ' + ONES[n % 10];
    } else if (n > 0) {
      s += ONES[n];
    }
    return s;
  }

  /** 1250.5 -> "Rupees One Thousand Two Hundred Fifty and Fifty Paise Only" */
  function amountInWords(amount) {
    const total = Math.round(Math.abs(amount) * 100);
    let rupees = Math.floor(total / 100);
    const paise = total % 100;
    if (rupees === 0 && paise === 0) return 'Rupees Zero Only';
    const parts = [];
    const crore = Math.floor(rupees / 10000000); rupees %= 10000000;
    const lakh = Math.floor(rupees / 100000); rupees %= 100000;
    const thousand = Math.floor(rupees / 1000); rupees %= 1000;
    if (crore) parts.push(below1000(crore) + ' Crore');
    if (lakh) parts.push(below1000(lakh) + ' Lakh');
    if (thousand) parts.push(below1000(thousand) + ' Thousand');
    if (rupees) parts.push(below1000(rupees));
    let words = 'Rupees ' + (parts.length ? parts.join(' ') : 'Zero');
    if (paise) words += ' and ' + below1000(paise) + ' Paise';
    return words + ' Only';
  }

  function stateOptionsHtml() {
    return STATES.map(function (s) {
      return '<option value="' + s[0] + '">' + esc(s[1]) + ' (' + s[0] + ')</option>';
    }).join('');
  }

  /** Prepare the New Bill form: state dropdown, date, custom fields, first row. */
  function setupBillForm() {
    const form = $('newBillForm');
    if (!form) return;

    // Turn the customer state text input into a dropdown
    const stateEl = $('newbill-customer-state-code');
    if (stateEl && stateEl.tagName === 'INPUT') {
      const sel = document.createElement('select');
      sel.id = 'newbill-customer-state-code';
      sel.className = 'form-select';
      sel.innerHTML = stateOptionsHtml();
      stateEl.parentNode.replaceChild(sel, stateEl);
    }

    // Live preview replaces the manual calculate button
    const calcBtn = $('btn-calculate-totals');
    if (calcBtn) calcBtn.style.display = 'none';

    applyBillDefaults();
    if ($('line-items-table-body').children.length === 0) addLineRow();
    recalcTotals();
  }

  function applyBillDefaults() {
    const dateEl = $('newbill-invoice-date');
    if (dateEl) dateEl.value = todayStr();
    const stateEl = $('newbill-customer-state-code');
    if (stateEl && state.shopStateCode) stateEl.value = state.shopStateCode;
    const pos = $('newbill-place-of-supply');
    if (pos) pos.value = state.shopStateCode;
    const container = $('newbill-custom-fields-container');
    if (container) renderFields(container, state.billFields, null, 'bf-');
  }

  function productOptionsHtml() {
    return '<option value="">-- Free text item --</option>' + state.products.map(function (p) {
      return '<option value="' + esc(p.id) + '">' + esc(p.name) + '</option>';
    }).join('');
  }

  function refreshProductSelects() {
    document.querySelectorAll('#line-items-table-body .li-product').forEach(function (sel) {
      const keep = sel.value;
      sel.innerHTML = productOptionsHtml();
      sel.value = keep;
    });
  }

  function renumberRows() {
    document.querySelectorAll('#line-items-table-body tr').forEach(function (tr, i) {
      const cell = tr.querySelector('.sno');
      if (cell) cell.textContent = i + 1;
    });
  }

  function addLineRow() {
    const tbody = $('line-items-table-body');
    if (!tbody) return;
    state.lineSeq += 1;
    const tr = document.createElement('tr');
    tr.dataset.row = state.lineSeq;
    tr.innerHTML =
      '<td class="sno"></td>' +
      '<td style="min-width:220px">' +
      '<select class="form-select form-select-sm mb-1 li-product">' + productOptionsHtml() + '</select>' +
      '<input type="text" class="form-control form-control-sm li-desc" placeholder="Description">' +
      '</td>' +
      '<td><input type="text" class="form-control form-control-sm li-hsn" style="min-width:90px"></td>' +
      '<td><input type="number" min="0" step="any" class="form-control form-control-sm li-qty" value="1" style="min-width:80px"></td>' +
      '<td><input type="number" min="0" step="any" class="form-control form-control-sm li-rate" value="0" style="min-width:90px"></td>' +
      '<td><input type="number" min="0" max="100" step="any" class="form-control form-control-sm li-disc" value="0" style="min-width:80px"></td>' +
      '<td><input type="number" min="0" max="100" step="any" class="form-control form-control-sm li-gst" value="' + esc(state.defaultGstRate) + '" style="min-width:80px"></td>' +
      '<td class="li-amount text-end">0.00</td>' +
      '<td><button type="button" class="btn btn-icon btn-outline-danger li-remove" title="Remove"><i class="bi bi-trash"></i></button></td>';
    tbody.appendChild(tr);
    renumberRows();
    recalcTotals();
  }

  function onProductPicked(select) {
    const tr = select.closest('tr');
    const p = state.products.find(function (x) { return String(x.id) === String(select.value); });
    if (!p) return;
    tr.querySelector('.li-desc').value = p.name || '';
    tr.querySelector('.li-hsn').value = p.hsnCode || '';
    tr.querySelector('.li-rate').value = (p.price !== null && p.price !== undefined) ? p.price : 0;
    tr.querySelector('.li-gst').value = (p.gstRate !== null && p.gstRate !== undefined) ? p.gstRate : state.defaultGstRate;
    recalcTotals();
  }

  /** Live preview. The server result is final. */
  function recalcTotals() {
    const stateEl = $('newbill-customer-state-code');
    const custState = stateEl ? stateEl.value : '';
    const inter = !!(state.shopStateCode && custState && state.shopStateCode !== custState);

    let taxable = 0, cgst = 0, sgst = 0, igst = 0;
    document.querySelectorAll('#line-items-table-body tr').forEach(function (tr) {
      const qty = num(tr.querySelector('.li-qty').value);
      const rate = num(tr.querySelector('.li-rate').value);
      const disc = num(tr.querySelector('.li-disc').value);
      const gst = num(tr.querySelector('.li-gst').value);
      const base = qty * rate;
      const lineTaxable = round2(base - (base * disc / 100));
      const tax = round2(lineTaxable * gst / 100);
      taxable += lineTaxable;
      if (inter) {
        igst += tax;
      } else {
        const half = round2(tax / 2);
        cgst += half;
        sgst += round2(tax - half);
      }
      tr.querySelector('.li-amount').textContent = money(lineTaxable + tax);
    });

    taxable = round2(taxable); cgst = round2(cgst); sgst = round2(sgst); igst = round2(igst);
    const exact = round2(taxable + cgst + sgst + igst);
    const rounded = Math.round(exact);
    const roundOff = round2(rounded - exact);

    function put(id, text) { const el = $(id); if (el) el.textContent = text; }
    put('newbill-taxable-amount', money(taxable));
    put('newbill-cgst-amount', money(cgst));
    put('newbill-sgst-amount', money(sgst));
    put('newbill-igst-amount', money(igst));
    put('newbill-round-off-amount', money(roundOff));
    put('newbill-total-amount', money(rounded));
    put('newbill-total-amount-words', exact > 0 ? amountInWords(rounded) : '');
  }

  function alertBox(message, type) {
    const box = $('newbill-alert');
    if (box) box.innerHTML = message ? '<div class="alert alert-' + type + '">' + esc(message) + '</div>' : '';
  }

  async function submitBill() {
    alertBox('', 'info');

    const name = $('newbill-customer-name').value.trim();
    if (!name) { alertBox('Customer name is required.', 'danger'); return; }

    let gstin = $('newbill-customer-gstin').value.trim().toUpperCase();
    if (gstin && !GSTIN_RE.test(gstin)) {
      alertBox('Invalid GSTIN. It must be 15 characters, for example 27ABCDE1234F1Z5.', 'danger');
      return;
    }

    const g = gatherFields(state.billFields, 'bf-');
    if (g.missing.length) { alertBox('Required: ' + esc(g.missing.join(', ')), 'danger'); return; }

    const items = [];
    const rows = document.querySelectorAll('#line-items-table-body tr');
    for (let i = 0; i < rows.length; i++) {
      const tr = rows[i];
      const desc = tr.querySelector('.li-desc').value.trim();
      const qty = num(tr.querySelector('.li-qty').value);
      const rate = num(tr.querySelector('.li-rate').value);
      if (!desc || qty <= 0 || rate < 0) {
        alertBox('Line ' + (i + 1) + ': enter a description, a quantity above 0 and a valid rate.', 'danger');
        return;
      }
      const item = {
        description: desc,
        hsnCode: tr.querySelector('.li-hsn').value.trim(),
        quantity: qty,
        rate: rate,
        gstRate: num(tr.querySelector('.li-gst').value),
        discountPercent: num(tr.querySelector('.li-disc').value)
      };
      const pid = tr.querySelector('.li-product').value;
      if (pid) item.productId = Number(pid);
      items.push(item);
    }
    if (items.length === 0) { alertBox('Add at least one line item.', 'danger'); return; }

    const body = {
      customerName: name,
      customerAddress: $('newbill-customer-address').value.trim(),
      customerStateCode: $('newbill-customer-state-code').value || state.shopStateCode,
      invoiceDate: ($('newbill-invoice-date') && $('newbill-invoice-date').value) || todayStr(),
      lineItems: items
    };
    if (gstin) body.customerGstin = gstin;
    if (Object.keys(g.values).length) body.custom = g.values;

    const submitBtn = document.querySelector('#newBillForm button[type="submit"]');
    if (submitBtn) submitBtn.disabled = true;
    alertBox('Saving bill...', 'info');
    try {
      const saved = await api('/api/bills', { method: 'POST', body: JSON.stringify(body) });
      const no = saved && saved.invoiceNumber ? saved.invoiceNumber : '';
      alertBox(
        'Bill saved. Invoice number: <strong>' + esc(no) + '</strong> ' +
        '<button type="button" class="btn btn-sm btn-success ms-2" data-action="pdf" data-id="' + esc(saved.id) +
        '" data-no="' + esc(no) + '">Download PDF</button>',
        'success'
      );
      $('newBillForm').reset();
      $('line-items-table-body').innerHTML = '';
      state.lineSeq = 0;
      applyBillDefaults();
      addLineRow();
      recalcTotals();
    } catch (e) {
      if (e.message !== 'Unauthorized') alertBox(esc(e.message), 'danger');
    } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
  }

  /* ------------------------------------------------------------------ */
  /* 4. BILLS LIST                                                       */
  /* ------------------------------------------------------------------ */

  async function loadBills() {
    const tbody = $('bills-table-body');
    if (!tbody) return;
    const params = new URLSearchParams();
    if ($('bills-date-from').value) params.set('from', $('bills-date-from').value);
    if ($('bills-date-to').value) params.set('to', $('bills-date-to').value);
    if ($('bills-search').value.trim()) params.set('search', $('bills-search').value.trim());
    const qs = params.toString();
    try {
      const bills = await api('/api/bills' + (qs ? '?' + qs : ''));
      if (!Array.isArray(bills) || bills.length === 0) {
        tbody.innerHTML = '<tr><td colspan="6" class="text-center text-muted">No bills found</td></tr>';
        return;
      }
      tbody.innerHTML = bills.map(function (b) {
        return '<tr>' +
          '<td>' + esc(b.invoiceNumber) + '</td>' +
          '<td>' + esc(String(b.invoiceDate || '').substring(0, 10)) + '</td>' +
          '<td>' + esc(b.customerName) + '</td>' +
          '<td>' + esc(b.customerGstin) + '</td>' +
          '<td class="text-end">' + money(b.totalAmount) + '</td>' +
          '<td class="text-end">' +
          '<button type="button" class="btn btn-icon btn-outline-primary me-1" data-action="view-bill" data-id="' + esc(b.id) + '" title="View"><i class="bi bi-eye"></i></button>' +
          '<button type="button" class="btn btn-icon btn-outline-success" data-action="pdf" data-id="' + esc(b.id) + '" data-no="' + esc(b.invoiceNumber) + '" title="PDF"><i class="bi bi-file-earmark-arrow-down"></i></button>' +
          '</td></tr>';
      }).join('');
    } catch (e) {
      if (e.message !== 'Unauthorized') {
        const box = $('bills-alert');
        if (box) box.innerHTML = '<div class="alert alert-danger">' + esc(e.message) + '</div>';
      }
    }
  }

  function resetBillFilters() {
    $('bills-date-from').value = '';
    $('bills-date-to').value = '';
    $('bills-search').value = '';
    loadBills();
  }

  /* ------------------------------------------------------------------ */
  /* 5. REPORTS                                                          */
  /* ------------------------------------------------------------------ */

  function reportAlert(message, type) {
    const box = $('gst-summary-alert');
    if (box) box.innerHTML = message ? '<div class="alert alert-' + type + '">' + esc(message) + '</div>' : '';
  }

  function exportAlert(message, type) {
    const box = $('export-alert');
    if (box) box.innerHTML = message ? '<div class="alert alert-' + type + '">' + esc(message) + '</div>' : '';
  }

  async function loadGstSummary() {
    const month = $('report-month').value;
    if (!month) {
      reportAlert('Please select a month', 'warning');
      return;
    }
    reportAlert('Loading...', 'info');
    try {
      const data = await api('/api/reports/gst-summary?month=' + encodeURIComponent(month));
      renderGstSummary(data);
      reportAlert('', '');
    } catch (e) {
      if (e.message !== 'Unauthorized') reportAlert(esc(e.message), 'danger');
    }
  }

  function renderGstSummary(data) {
    const sales = data.sales || {};

    $('sales-count').textContent = sales.count || 0;
    $('sales-taxable').textContent = money(sales.taxable);
    $('sales-cgst').textContent = money(sales.cgst);
    $('sales-sgst').textContent = money(sales.sgst);
    $('sales-igst').textContent = money(sales.igst);
    $('sales-total').textContent = money(sales.total);

    $('gst-summary-section').classList.remove('d-none');
  }

  async function exportCsv(e) {
    e.preventDefault();
    const from = $('export-from').value;
    const to = $('export-to').value;

    if (!from || !to) {
      exportAlert('Please select both dates', 'warning');
      return;
    }

    const btn = $('btn-export-csv');
    btn.disabled = true;
    btn.textContent = 'Downloading...';
    exportAlert('Preparing CSV...', 'info');

    try {
      const res = await fetch('/api/reports/export?from=' + encodeURIComponent(from) +
        '&to=' + encodeURIComponent(to), {
        credentials: 'same-origin'
      });
      if (res.status === 401) {
        window.location.href = '/admin-login.html';
        throw new Error('Unauthorized');
      }
      if (!res.ok) {
        const err = await res.text();
        throw new Error(err || 'Export failed');
      }
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'sales_export_' + from + '_to_' + to + '.csv';
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      exportAlert('CSV downloaded successfully', 'success');
    } catch (e) {
      if (e.message !== 'Unauthorized') exportAlert(esc(e.message), 'danger');
    } finally {
      btn.disabled = false;
      btn.textContent = 'Download CSV';
    }
  }
  /* ------------------------------------------------------------------ */
  /* 7. BILL VIEW MODAL                                                  */
  /* ------------------------------------------------------------------ */

  function ensureBillModal() {
    if ($('billViewModal')) return;
    const div = document.createElement('div');
    div.innerHTML =
      '<div class="modal fade" id="billViewModal" tabindex="-1" aria-hidden="true">' +
      '<div class="modal-dialog modal-lg"><div class="modal-content">' +
      '<div class="modal-header"><h5 class="modal-title" id="billViewTitle"></h5>' +
      '<button type="button" class="btn-close" data-bs-dismiss="modal" aria-label="Close"></button></div>' +
      '<div class="modal-body" id="billViewBody"></div>' +
      '<div class="modal-footer">' +
      '<button type="button" class="btn btn-success" id="billViewPdf" data-action="pdf"><i class="bi bi-file-earmark-arrow-down me-1"></i>Download PDF</button>' +
      '<button type="button" class="btn btn-ghost" data-bs-dismiss="modal">Close</button>' +
      '</div></div></div></div>';
    document.body.appendChild(div.firstChild);
  }

  function pick(obj, keys) {
    for (let i = 0; i < keys.length; i++) {
      if (obj[keys[i]] !== undefined && obj[keys[i]] !== null) return obj[keys[i]];
    }
    return '';
  }

  async function viewBill(id) {
    ensureBillModal();
    try {
      const b = await api('/api/bills/' + id);
      $('billViewTitle').textContent = 'Invoice ' + (b.invoiceNumber || '');
      const pdfBtn = $('billViewPdf');
      pdfBtn.dataset.id = b.id;
      pdfBtn.dataset.no = b.invoiceNumber || '';

      const items = b.items || b.lineItems || [];
      const itemRows = items.map(function (it, i) {
        return '<tr><td>' + (i + 1) + '</td><td>' + esc(it.description) + '</td><td>' + esc(pick(it, ['hsn', 'hsnCode'])) +
          '</td><td class="text-end">' + esc(pick(it, ['quantity', 'qty'])) + '</td><td class="text-end">' + money(it.rate) +
          '</td><td class="text-end">' + esc(it.gstRate) + '</td><td class="text-end">' + money(pick(it, ['taxableAmount', 'taxable'])) +
          '</td><td class="text-end">' + money(pick(it, ['totalAmount', 'total'])) + '</td></tr>';
      }).join('');

      const custom = b.customFields || b.custom || {};
      const customHtml = Object.keys(custom).map(function (k) {
        return '<div><strong>' + esc(k) + ':</strong> ' + esc(custom[k]) + '</div>';
      }).join('');

      $('billViewBody').innerHTML =
        '<div class="mb-3"><div><strong>Date:</strong> ' + esc(String(b.invoiceDate || '').substring(0, 10)) + '</div>' +
        '<div><strong>Customer:</strong> ' + esc(b.customerName) + '</div>' +
        '<div><strong>GSTIN:</strong> ' + esc(b.customerGstin) + '</div>' +
        '<div><strong>State code:</strong> ' + esc(b.customerStateCode) + '</div>' + customHtml + '</div>' +
        '<div class="table-responsive"><table class="table table-sm table-bordered"><thead class="table-light"><tr>' +
        '<th>#</th><th>Item</th><th>HSN</th><th class="text-end">Qty</th><th class="text-end">Rate</th>' +
        '<th class="text-end">GST %</th><th class="text-end">Taxable</th><th class="text-end">Total</th></tr></thead><tbody>' +
        (itemRows || '<tr><td colspan="8" class="text-center text-muted">No item details returned</td></tr>') +
        '</tbody></table></div>' +
        '<table class="table table-sm table-borderless w-auto ms-auto">' +
        '<tr><td>Taxable</td><td class="text-end">' + money(pick(b, ['taxableAmount', 'taxable'])) + '</td></tr>' +
        '<tr><td>CGST</td><td class="text-end">' + money(pick(b, ['cgstAmount', 'cgst'])) + '</td></tr>' +
        '<tr><td>SGST</td><td class="text-end">' + money(pick(b, ['sgstAmount', 'sgst'])) + '</td></tr>' +
        '<tr><td>IGST</td><td class="text-end">' + money(pick(b, ['igstAmount', 'igst'])) + '</td></tr>' +
        '<tr><td>Round off</td><td class="text-end">' + money(pick(b, ['roundOff'])) + '</td></tr>' +
        '<tr><td><strong>Total</strong></td><td class="text-end"><strong>' + money(b.totalAmount) + '</strong></td></tr></table>';

      bootstrap.Modal.getOrCreateInstance($('billViewModal')).show();
    } catch (e) {
      if (e.message !== 'Unauthorized') toast(e.message, 'danger');
    }
  }

  /* ------------------------------------------------------------------ */
  /* 8. SIDEBAR NAVIGATION                                               */
  /* ------------------------------------------------------------------ */

  function switchTab(tabId) {
    // Update sidebar active state
    document.querySelectorAll('.sidebar-link').forEach(function(link) {
      link.classList.toggle('active', link.dataset.tab === tabId);
    });

    // Update tab panes
    document.querySelectorAll('.tab-pane').forEach(function(pane) {
      pane.classList.toggle('show', pane.id === tabId + '-pane');
      pane.classList.toggle('active', pane.id === tabId + '-pane');
    });

    state.currentTab = tabId;

    // Load data for specific tabs
    if (tabId === 'bills') loadBills();
    if (tabId === 'newbill') {
      loadProducts(''); // Refresh products for line item dropdown
    }
    if (tabId === 'reports') {
      const monthEl = $('report-month');
      if (monthEl && !monthEl.value) {
        const now = new Date();
        monthEl.value = now.getFullYear() + '-' + String(now.getMonth() + 1).padStart(2, '0');
      }
    }
  }

  function initSidebar() {
    const sidebar = $('sidebar');
    const overlay = $('sidebarOverlay');
    const toggleBtn = $('sidebarToggle');

    // Sidebar link clicks
    document.querySelectorAll('.sidebar-link').forEach(function(link) {
      link.addEventListener('click', function(e) {
        e.preventDefault();
        const tab = this.dataset.tab;
        if (tab) switchTab(tab);
        
        // Close sidebar on mobile
        if (window.innerWidth < 992) {
          sidebar.classList.remove('open');
          overlay.classList.remove('visible');
        }
      });
    });

    // Toggle button
    if (toggleBtn) {
      toggleBtn.addEventListener('click', function() {
        sidebar.classList.toggle('open');
        overlay.classList.toggle('visible');
      });
    }

    // Overlay click closes sidebar
    if (overlay) {
      overlay.addEventListener('click', function() {
        sidebar.classList.remove('open');
        overlay.classList.remove('visible');
      });
    }

    // Close sidebar on resize to desktop
    window.addEventListener('resize', function() {
      if (window.innerWidth >= 992) {
        sidebar.classList.remove('open');
        overlay.classList.remove('visible');
      }
    });
  }

  /* ------------------------------------------------------------------ */
  /* 9. INIT + EVENTS                                                    */
  /* ------------------------------------------------------------------ */

  function bindEvents() {
    // One delegated click handler for all buttons
    document.addEventListener('click', function (e) {
      const t = e.target.closest('button, [data-action]');
      if (!t) return;
      const action = t.dataset.action;

      if (action === 'edit-product') return openEditProduct(t.dataset.id);
      if (action === 'delete-product') return deleteProduct(t.dataset.id);
      if (action === 'pdf') return downloadPdf(t.dataset.id, t.dataset.no);
      if (action === 'view-bill') return viewBill(t.dataset.id);

      switch (t.id) {
        case 'btn-add-product':
        case 'btn-add-product-empty': return openAddProduct();
        case 'btn-save-product': return saveProduct();
        case 'btn-add-line-item': return addLineRow();
        case 'btn-filter-bills': return loadBills();
        case 'btn-reset-filters': return resetBillFilters();
        case 'btn-load-gst-summary': return loadGstSummary();
        case 'btn-export-csv': return exportCsv(e);
        default: return undefined;
      }
    });

    document.addEventListener('keydown', function (e) {
      if (e.key !== 'Enter') return;
      if (e.target.id === 'product-search' || e.target.closest('.search-box')) { e.preventDefault(); loadProducts($('product-search').value.trim()); }
      if (e.target.id === 'bills-search') { e.preventDefault(); loadBills(); }
    });

    document.addEventListener('submit', function (e) {
      if (e.target.id === 'newBillForm') {
        e.preventDefault();
        submitBill();
      } else if (e.target.id === 'productForm') {
        e.preventDefault();
        saveProduct();
      } else if (e.target.id === 'export-form') {
        e.preventDefault();
        exportCsv(e);
      }
    });

    // Line item inputs (delegated so new rows work automatically)
    const tbody = $('line-items-table-body');
    if (tbody) {
      tbody.addEventListener('input', recalcTotals);
      tbody.addEventListener('change', function (e) {
        if (e.target.classList.contains('li-product')) onProductPicked(e.target);
        recalcTotals();
      });
      tbody.addEventListener('click', function (e) {
        if (e.target.closest('.li-remove')) {
          const tr = e.target.closest('tr');
          if (tr) tr.remove();
          renumberRows();
          recalcTotals();
        }
      });
    }

    const stateEl = $('newbill-customer-state-code');
    if (stateEl) stateEl.addEventListener('change', recalcTotals);
  }

  async function startApp() {
    let cfg;
    try {
      cfg = await api('/api/config');
    } catch (e) {
      if (e.message !== 'Unauthorized') fatal('Could not load shop configuration: ' + e.message);
      return;
    }
    if (!cfg || !cfg.shopName) { fatal('Invalid shop configuration.'); return; }

    const conf = cfg.config || {};
    state.shopName = cfg.shopName;
    state.productFields = conf.productFields || [];
    state.billFields = conf.billFields || [];
    state.shopStateCode = conf.stateCode ? String(conf.stateCode).padStart(2, '0') : '';
    state.defaultGstRate = (conf.defaultGstRate !== undefined && conf.defaultGstRate !== null) ? conf.defaultGstRate : 18;
    state.userEmail = cfg.userEmail || '';

    // Populate user menu (topbar)
    const avatar = $('userAvatar');
    const nameDisplay = $('userNameDisplay');
    const emailDisplay = $('userEmailDisplay');
    if (avatar) {
      const initial = state.shopName ? state.shopName.trim().charAt(0).toUpperCase() : '?';
      avatar.textContent = initial;
    }
    if (nameDisplay) nameDisplay.textContent = state.shopName;
    if (emailDisplay) emailDisplay.textContent = state.userEmail || 'Shopkeeper';

    // Populate sidebar user info
    const sidebarAvatar = $('sidebarUserAvatar');
    const sidebarName = $('sidebarUserName');
    if (sidebarAvatar) {
      const initial = state.shopName ? state.shopName.trim().charAt(0).toUpperCase() : '?';
      sidebarAvatar.textContent = initial;
    }
    if (sidebarName) sidebarName.textContent = state.shopName;

    const app = $('app-content');
    if (app) app.style.display = 'block';

    setupBillForm();
    initSidebar();
    bindEvents();
    await loadProducts('');
  }

  /** Session-based start: no token. Unauthenticated users are sent to the login page. */
  function init() {
    syncLogoutToken();
    const logoutForm = document.getElementById('logout-form');
    if (logoutForm) {
      // Refresh the CSRF token right before the POST so it is never stale
      logoutForm.addEventListener('submit', syncLogoutToken);
    }
    startApp();
  }

  /** Copies the XSRF-TOKEN cookie into the logout form's hidden _csrf field. */
  function syncLogoutToken() {
    const csrfInput = document.getElementById('logout-csrf-token');
    const m = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]+)/);
    if (csrfInput && m) csrfInput.value = decodeURIComponent(m[1]);
  }

  document.addEventListener('DOMContentLoaded', init);
})();