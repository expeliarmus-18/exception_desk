export const CATEGORIES = [
  'DELAYED_SHIPMENT', 'DELIVERED_NOT_RECEIVED', 'INCORRECT_OR_DAMAGED_PRODUCT',
];

export const STATUSES = [
  'OPEN', 'INVESTIGATING', 'RECOMMENDATION_READY', 'PENDING_APPROVAL',
  'RESOLVED', 'REJECTED', 'INVESTIGATION_FAILED',
];

const LABELS = {
  DELAYED_SHIPMENT: 'Delayed shipment',
  DELIVERED_NOT_RECEIVED: 'Delivered, not received',
  INCORRECT_OR_DAMAGED_PRODUCT: 'Incorrect or damaged product',
  OPEN: 'Open', INVESTIGATING: 'Investigating', RECOMMENDATION_READY: 'Recommendation ready',
  PENDING_APPROVAL: 'Pending approval', RESOLVED: 'Resolved', REJECTED: 'Rejected',
  INVESTIGATION_FAILED: 'Investigation failed', SUCCEEDED: 'Succeeded', FAILED: 'Failed',
  RUNNING: 'Running', CHECK_CARRIER_STATUS: 'Check carrier status',
  REQUEST_CARRIER_INVESTIGATION: 'Request carrier investigation',
  REQUEST_PRODUCT_EVIDENCE: 'Request product evidence', MANUAL_REVIEW: 'Manual review',
  order_investigation: 'Order investigation', policy_retrieval: 'Policy retrieval',
  classification: 'Classification', resolution: 'Resolution',
};
export function label(value) {
  if (!value) return '—';
  return LABELS[value] || String(value).toLowerCase().replace(/_/g, ' ').replace(/^./, ch => ch.toUpperCase());
}
export const shortId = id => id ? String(id).slice(0, 8).toUpperCase() : '—';
export const caseRef = id => 'ED-' + shortId(id);
export function date(value) {
  if (!value) return '—';
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? '—' : new Intl.DateTimeFormat(undefined, {
    dateStyle: 'medium', timeStyle: 'short',
  }).format(parsed);
}
export function money(value, currency='INR') {
  const n = Number(value);
  if (!Number.isFinite(n)) return '—';
  try { return new Intl.NumberFormat('en-IN', { style: 'currency', currency }).format(n); }
  catch { return n.toFixed(2) + ' ' + currency; }
}
export function allowedActions(user, c, latest) {
  const actions = { assign: false, investigate: false, submit: false, decide: false };
  if (!user || !c) return actions;
  const eligible = ['OPEN', 'REJECTED', 'INVESTIGATION_FAILED'].includes(c.status);
  const analyst = user.role === 'ANALYST' && user.id === c.assignedTo;
  const success = latest && latest.status === 'SUCCEEDED' && latest.caseId === c.id;
  actions.assign = user.role === 'MANAGER' && eligible;
  actions.investigate = analyst && eligible;
  actions.submit = analyst && c.status === 'RECOMMENDATION_READY' && Boolean(success);
  actions.decide = user.role === 'MANAGER' && c.status === 'PENDING_APPROVAL' && Boolean(success) && !latest.approval;
  return actions;
}
export function workflowPayload(action, current, fields={}) {
  if (!Number.isSafeInteger(current?.version) || current.version < 0) throw new Error('Refresh the case before continuing.');
  const payload = { expectedVersion: current.version };
  if (action === 'assign') {
    if (!fields.analystId) throw new Error('Choose an analyst.');
    return { ...payload, analystId: fields.analystId };
  }
  if (action === 'investigate') return payload;
  if (!['submit','approve','reject'].includes(action)) throw new Error('Unknown action.');
  if (!fields.investigationId) throw new Error('Refresh to find the latest investigation.');
  if (action === 'submit') return { ...payload, investigationId: fields.investigationId };
  const reason = fields.reason?.trim();
  if (!reason || reason.length > 1000) throw new Error('Enter a reason (1–1000 characters).');
  return { ...payload, investigationId: fields.investigationId, reason };
}
export function actionMessage(action, response) {
  if (action === 'investigate') {
    if (response?.caseData?.status === 'INVESTIGATION_FAILED') {
      return { type: 'error', text: 'Investigation failed: ' + (response.investigation?.errorCode || 'Unknown error') + '. Review the attempt before starting a new one.' };
    }
    return { type: 'success', text: 'Investigation saved. Review the recommendation before submitting.' };
  }
  return {type:'success', text: ({assign:'Analyst assignment saved.',submit:'Recommendation submitted for manager approval.',approve:'Case marked resolved. No external business action was performed.',reject:'Recommendation rejected. The analyst can investigate again.'})[action] || 'Changes saved.'};
}
