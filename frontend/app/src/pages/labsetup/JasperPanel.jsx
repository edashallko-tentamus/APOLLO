// A template version designed in Jaspersoft Studio (2026-11-24): the steps, the starter and its sample data, the
// upload of the .jrxml file into the draft, the field list, and (for an uploaded version) its file to download.
import { useRef, useState } from 'react';
import { jasperFileUrl, jasperSampleUrl, jasperStarterUrl, saveTemplateDraft, uploadJasperTemplate } from '../../api/labsetup.js';
import { fileToBase64 } from '../inventory/dialogs.jsx';
import { useToast } from '../../components/Toasts.jsx';
import { Button } from 'react-bootstrap';

const List = ({ title, names, prefix }) => names.length > 0 && (
  <div className="jr-fields"><b>{title}</b> {names.map((n) => <code key={n}>{prefix}{'{'}{n}{'}'}</code>)}</div>);

export default function JasperPanel({ type, version, design, siteId, canEdit, choices, onChanged }) {
  const toast = useToast();
  const file = useRef(null);
  const [busy, setBusy] = useState(false);
  const uploaded = design?.engine === 'jasper';
  const fields = choices?.jasper || { parameters: [], images: [], fields: [] };

  async function upload(f) {
    if (!f) return;
    setBusy(true);
    try {
      await uploadJasperTemplate(version.id, { file_name: f.name, b64: await fileToBase64(f), reason: 'Jasper template uploaded' });
      toast('Template uploaded and checked: preview it, then ask for approval.');
      onChanged();
    } catch (e) { toast(e.message, 'err'); } finally { setBusy(false); if (file.current) file.current.value = ''; }
  }
  async function backToLims() {
    try { await saveTemplateDraft(version.id, {}, 'Designed in the LIMS again'); toast('This draft now uses the in-app designer (standard layout).'); onChanged(); }
    catch (e) { toast(e.message, 'err'); }
  }

  return <div className="jr-panel">
    {uploaded
      ? <p>This version is drawn by a template made in <b>Jaspersoft Studio</b>: <a href={jasperFileUrl(version.id, siteId)}>{design.file_name}</a>
        {design.photos > 0 && <> · prints {design.photos} sample photo{design.photos > 1 ? 's' : ''}</>}.</p>
      : <p>Instead of the in-app designer, this {type} can be designed in <b>Jaspersoft Studio</b> (free) and uploaded here.</p>}
    <ol className="jr-steps">
      <li>Install Jaspersoft Studio Community Edition 7 (free) on your computer (ask IT if you cannot install programs).</li>
      <li>Download the <a href={uploaded ? jasperFileUrl(version.id, siteId) : jasperStarterUrl(type)}>{uploaded ? 'current template' : 'starter template'}</a> and
        the <a href={jasperSampleUrl(type)}>sample data</a>; in Studio open the template and add a CSV data adapter on the sample data (first row is the header) to preview.</li>
      <li>Change the layout. Use only the fields listed below and DejaVu fonts; no queries, scripts, subreports, tables or charts.</li>
      <li>Save it as .jrxml and upload it into the draft. The LIMS checks it and fills it with sample data: anything that must print and is missing or unreadable is listed.</li>
    </ol>
    {canEdit && <div className="jr-actions">
      <input ref={file} type="file" accept=".jrxml" hidden onChange={(e) => upload(e.target.files[0])} />
      <Button size="sm" disabled={busy} onClick={() => file.current?.click()}>{busy ? 'Checking…' : uploaded ? 'Upload a new .jrxml…' : 'Upload a .jrxml template…'}</Button>
      {uploaded && <Button size="sm" variant="light" onClick={backToLims}>Use the in-app designer instead</Button>}
    </div>}
    <details className="jr-ref"><summary>Fields the template may use</summary>
      <List title="Parameters" names={fields.parameters} prefix="$P" />
      <List title="Images" names={fields.images} prefix="$P" />
      <List title={type === 'Invoice' ? 'Rows (one per invoice line)' : 'Rows (one per result; group by test_name)'} names={fields.fields} prefix="$F" />
      <div className="help">Expressions may join text with +, compare (== != &amp;&amp; || !), choose (a ? b : c) and use .trim(), .toUpperCase(), .toLowerCase(), .isEmpty(), .equals(…), .contains(…), .substring(…), .replace(…), String.valueOf(…).</div>
    </details>
  </div>;
}
