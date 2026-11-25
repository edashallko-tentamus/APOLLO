// The layout designer of a report template (migration 074): the page as rows, each row holding 1 to 3 blocks side by
// side with a width and an alignment. Blocks are dragged between rows (or moved with the arrow buttons), a block's
// own settings show when it is selected. It only offers what the server draws, so the checked COA values always
// print; the server checks every rule again when the draft is saved.
import { useState } from 'react';
import { Button, Form } from 'react-bootstrap';

const LABELS = {
  address: 'Address', contact: 'Contact', po: 'PO number', license: 'License',
  description: 'Description', matrix: 'Matrix', product: 'Product', batch: 'Batch', metrc_id: 'METRC ID', category: 'Compliance category',
  serving: 'Serving size', received: 'Received', condition: 'Condition',
  show_method: 'Method', show_test_version: 'Test version', show_tested_dates: 'Dates tested', show_loq: 'LOQ column',
  show_list_price: 'List price column', show_discount: 'Discount column', show_rush: 'Rush column', show_date: 'Date column',
  show_address: 'Lab address', show_accreditation: 'Accreditation statement',
};
const WIDTH_NAMES = { '1/3': 'A third', '1/2': 'Half', '2/3': 'Two thirds', 1: 'Whole row' };
const WIDTH_PCT = { '1/3': 33.333, '1/2': 50, '2/3': 66.667, 1: 100 };
const ALIGN_NAMES = { left: 'Left', center: 'Centre', right: 'Right' };
// blocks a template may leave out (the rest carry checked values or are required)
const OPTIONAL = { COA: ['logo', 'lab', 'photos', 'text'], Invoice: ['brand', 'terms', 'note', 'text'] };

const clone = (d) => JSON.parse(JSON.stringify(d));
const rowWidth = (row) => row.cells.reduce((s, c) => s + (WIDTH_PCT[c.width] || 100), 0);

function Ticks({ keys, values, onChange, disabled }) {
  return <div className="rt-ticks">{keys.map((k) => (
    <label key={k} className="cb"><Form.Check.Input type="checkbox" disabled={disabled} checked={values?.[k] !== false}
      onChange={(e) => onChange({ ...values, [k]: e.target.checked })} /> {LABELS[k] || k}</label>))}</div>;
}

function Text({ label, value, onChange, ro, area, max }) {
  return <div className="field"><label>{label}</label>
    <Form.Control size="sm" as={area ? 'textarea' : 'input'} rows={area ? 3 : undefined} maxLength={max} disabled={ro} value={value || ''} onChange={(e) => onChange(e.target.value)} /></div>;
}

function Theme({ d, set, choices, ro }) {
  const t = d.theme || {};
  const th = (k, v) => set({ ...d, theme: { ...t, [k]: v } });
  return <div className="rt-row">
    <div className="field"><label>Font</label>
      <Form.Select size="sm" disabled={ro} value={t.font} onChange={(e) => th('font', e.target.value)}>{choices.fonts.map((f) => <option key={f}>{f}</option>)}</Form.Select></div>
    <div className="field"><label>Text size</label>
      <Form.Select size="sm" disabled={ro} value={t.size} onChange={(e) => th('size', Number(e.target.value))}>{choices.sizes.map((s) => <option key={s} value={s}>{s} pt</option>)}</Form.Select></div>
    <div className="field"><label>Accent colour</label>
      <div className="rt-swatches" role="radiogroup" aria-label="Accent colour">{choices.accents.map((c) => (
        <button key={c} type="button" role="radio" aria-checked={t.accent === c} aria-label={c} disabled={ro} className={'rt-sw' + (t.accent === c ? ' on' : '')}
          style={{ background: c }} onClick={() => th('accent', c)} />))}</div></div>
  </div>;
}

// the selected block's own settings
function BlockSettings({ b, choices, ro, onChange }) {
  if (b.type === 'client') return <Ticks keys={choices.client_fields} values={b.fields} disabled={ro} onChange={(v) => onChange({ ...b, fields: v })} />;
  if (b.type === 'sample') return <Ticks keys={choices.sample_fields} values={b.fields} disabled={ro} onChange={(v) => onChange({ ...b, fields: v })} />;
  if (b.type === 'tests') return <Ticks keys={choices.test_options} values={b} disabled={ro} onChange={(v) => onChange({ ...b, ...v })} />;
  if (b.type === 'lab') return <Ticks keys={choices.lab_options} values={b} disabled={ro} onChange={(v) => onChange({ ...b, ...v })} />;
  if (b.type === 'photos') return <Form.Select size="sm" className="rt-narrow" disabled={ro} value={b.count ?? 0} onChange={(e) => onChange({ ...b, count: Number(e.target.value) })}>
    <option value={0}>No photos</option><option value={1}>1 photo</option><option value={2}>2 photos</option></Form.Select>;
  if (b.type === 'text') return <Form.Control size="sm" as="textarea" rows={3} maxLength={2000} disabled={ro} value={b.text || ''} onChange={(e) => onChange({ ...b, text: e.target.value })} />;
  return <div className="help">This block has no settings of its own.</div>;
}

export default function TemplateDesigner({ type, design: d, choices, readOnly: ro, onChange: set }) {
  const [sel, setSel] = useState(null); // [row, cell]
  const [drag, setDrag] = useState(null); // [row, cell] being dragged
  const names = Object.fromEntries((choices.blocks || []).map((b) => [b.type, b.name]));
  const rows = d.rows || [];
  const alone = new Set(choices.alone || []);
  const setRows = (r) => set({ ...d, rows: r });

  // move the block at [ri, ci] into row `to` at position `at`; a row number equal to rows.length, or `newRow`, makes a new row
  function moveBlock([ri, ci], to, at, newRow = false) {
    const r = clone(rows);
    const [b] = r[ri].cells.splice(ci, 1);
    let target = to;
    if (newRow) r.splice(to, 0, { cells: [], line_below: false });
    else if (to >= r.length) { r.push({ cells: [], line_below: false }); target = r.length - 1; }
    const cells = r[target].cells;
    const pos = at == null ? cells.length : Math.min(at, cells.length);
    cells.splice(pos, 0, b);
    const kept = r.filter((x) => x.cells.length);
    setRows(kept);
    const newRi = kept.indexOf(r[target]);
    setSel([newRi, kept[newRi].cells.indexOf(b)]);
  }
  const setCell = ([ri, ci], b) => { const r = clone(rows); r[ri].cells[ci] = b; setRows(r); };
  const moveRow = (ri, by) => { const r = clone(rows); const [x] = r.splice(ri, 1); r.splice(ri + by, 0, x); setRows(r); setSel(null); };
  const removeCell = ([ri, ci]) => { const r = clone(rows); r[ri].cells.splice(ci, 1); setRows(r.filter((x) => x.cells.length)); setSel(null); };
  const present = new Set(rows.flatMap((r) => r.cells.map((c) => c.type)));
  const addable = (OPTIONAL[type] || []).filter((t) => t === 'text' ? rows.flatMap((r) => r.cells).filter((c) => c.type === 'text').length < 5 : !present.has(t));
  function addBlock(t) {
    const b = { type: t, width: '1', align: 'left' };
    if (t === 'text') b.text = 'Type the text';
    if (t === 'photos') b.count = 1;
    if (t === 'lab') Object.assign(b, { show_address: true, show_accreditation: true });
    // a new block goes in a row of its own: before the COA's end rows, or last
    const end = new Set(choices.end || []);
    const at = type === 'COA' ? Math.max(0, rows.findIndex((r) => r.cells.some((c) => end.has(c.type)))) : rows.length;
    const r = clone(rows); r.splice(at < 0 ? r.length : at, 0, { cells: [b], line_below: false }); setRows(r); setSel([at, 0]);
  }
  const selected = sel && rows[sel[0]]?.cells[sel[1]];

  const dropOn = (e, fn) => { e.preventDefault(); if (drag) fn(drag); setDrag(null); };
  const dropZone = (at) => !ro && drag && (
    <div className="rt-newrow" onDragOver={(e) => e.preventDefault()} onDrop={(e) => dropOn(e, (from) => moveBlock(from, at, null, true))}>Drop here for a new row</div>);

  return <div className="rt-design">
    <Theme d={d} set={set} choices={choices} ro={ro} />
    <div className="rt-row">
      <Text label="Title" value={d.title} max={80} ro={ro} onChange={(v) => set({ ...d, title: v })} />
      {type === 'Invoice' && <>
        <Text label="Credit note title" value={d.credit_title} max={80} ro={ro} onChange={(v) => set({ ...d, credit_title: v })} />
        <Text label="Company line (under the lab's name)" value={d.company_line} max={120} ro={ro} onChange={(v) => set({ ...d, company_line: v })} />
      </>}
    </div>

    <div className="rt-layout-head"><b>Page layout</b>
      <span className="help">Drag a block onto another row, or use the arrows. Click a block for its settings. A row holds up to 3 blocks.</span></div>
    <div className="rt-page" aria-label="Page layout">
      {rows.map((row, ri) => {
        const over = rowWidth(row) > 100.01;
        return <div key={ri}>
          {dropZone(ri)}
          <div className={'rt-prow' + (row.line_below ? ' ruled' : '') + (over ? ' over' : '')} onDragOver={(e) => e.preventDefault()}
            onDrop={(e) => dropOn(e, (from) => moveBlock(from, ri, null))}>
            <div className="rt-pcells">
              {row.cells.map((c, ci) => {
                const isSel = sel && sel[0] === ri && sel[1] === ci;
                return <div key={ci} className={'rt-cell al-' + c.align + (isSel ? ' sel' : '')} style={{ flexBasis: (WIDTH_PCT[c.width] || 100) + '%' }}
                  draggable={!ro && !alone.has(c.type)} onDragStart={() => setDrag([ri, ci])} onDragEnd={() => setDrag(null)}
                  onDragOver={(e) => e.preventDefault()} onDrop={(e) => { e.stopPropagation(); dropOn(e, (from) => moveBlock(from, ri, ci)); }}
                  onClick={() => setSel([ri, ci])} role="button" tabIndex={0} aria-pressed={isSel}
                  onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); setSel([ri, ci]); } }}>
                  <div className="rt-cname">{names[c.type] || c.type}</div>
                  {!ro && !alone.has(c.type) && <div className="rt-cmove" onClick={(e) => e.stopPropagation()}>
                    <Button size="sm" variant="light" className="mini" aria-label="Move left" disabled={ci === 0} onClick={() => moveBlock([ri, ci], ri, ci - 1)}>←</Button>
                    <Button size="sm" variant="light" className="mini" aria-label="Move right" disabled={ci === row.cells.length - 1} onClick={() => moveBlock([ri, ci], ri, ci + 1)}>→</Button>
                    <Button size="sm" variant="light" className="mini" aria-label="Move to the row above" onClick={() => ri === 0 ? moveBlock([ri, ci], 0, null, true) : moveBlock([ri, ci], ri - 1, null)}>↑</Button>
                    <Button size="sm" variant="light" className="mini" aria-label="Move to the row below" onClick={() => moveBlock([ri, ci], ri + 1, null)}>↓</Button>
                  </div>}
                </div>;
              })}
            </div>
            {!ro && <div className="rt-rowtools">
              <Button size="sm" variant="light" className="mini" aria-label="Move this row up" disabled={ri === 0} onClick={() => moveRow(ri, -1)}>Row ↑</Button>
              <Button size="sm" variant="light" className="mini" aria-label="Move this row down" disabled={ri === rows.length - 1} onClick={() => moveRow(ri, 1)}>Row ↓</Button>
              <label className="cb"><Form.Check.Input type="checkbox" checked={!!row.line_below}
                onChange={(e) => { const r = clone(rows); r[ri].line_below = e.target.checked; setRows(r); }} /> Line below</label>
            </div>}
            {over && <div className="rt-warn">These blocks are wider than the page: make one narrower.</div>}
          </div>
        </div>;
      })}
      {dropZone(rows.length)}
    </div>
    {!ro && addable.length > 0 && <div className="rt-add">
      <Form.Select size="sm" className="rt-narrow" value="" aria-label="Add a block" onChange={(e) => e.target.value && addBlock(e.target.value)}>
        <option value="">+ Add a block…</option>{addable.map((t) => <option key={t} value={t}>{names[t] || t}</option>)}</Form.Select></div>}

    {selected && <div className="rt-block">
      <div className="rt-bhead"><b>{names[selected.type]}</b>
        {!ro && (OPTIONAL[type] || []).includes(selected.type) && <Button size="sm" variant="light" className="mini" onClick={() => removeCell(sel)}>Remove block</Button>}</div>
      <div className="rt-row">
        <div className="field"><label>Width</label>
          <Form.Select size="sm" disabled={ro || alone.has(selected.type)} value={selected.width} onChange={(e) => setCell(sel, { ...selected, width: e.target.value })}>
            {choices.widths.map((w) => <option key={w} value={w}>{WIDTH_NAMES[w]}</option>)}</Form.Select></div>
        <div className="field"><label>Align</label>
          <Form.Select size="sm" disabled={ro} value={selected.align} onChange={(e) => setCell(sel, { ...selected, align: e.target.value })}>
            {choices.aligns.map((a) => <option key={a} value={a}>{ALIGN_NAMES[a]}</option>)}</Form.Select></div>
      </div>
      <BlockSettings b={selected} choices={choices} ro={ro} onChange={(b) => setCell(sel, b)} />
    </div>}

    {type === 'Invoice' ? <>
      <Ticks keys={choices.invoice_flags} values={d} disabled={ro} onChange={(v) => set({ ...d, ...v })} />
      <Text label="Payment text (used when the lab has no remit-to details)" area max={2000} value={d.payment_text} ro={ro} onChange={(v) => set({ ...d, payment_text: v })} />
      <Text label="Footer text" area max={2000} value={d.footer_text} ro={ro} onChange={(v) => set({ ...d, footer_text: v })} />
    </> : <Text label="Statement (printed after the decision rule)" area max={2000} value={d.disclaimer} ro={ro} onChange={(v) => set({ ...d, disclaimer: v })} />}
  </div>;
}
