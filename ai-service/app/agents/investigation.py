from datetime import datetime, timezone

from app.agents.schemas import (
    CaseCategory, CaseSnapshot, ClassificationDraft, EvidenceFact, EvidenceReport,
    InvestigationRequest, ToolName,
)

# Mandatory evidence cannot be omitted by the classifier.
REQUIRED_TOOLS = {
    CaseCategory.DELAYED_SHIPMENT: (ToolName.ORDER, ToolName.SHIPMENTS, ToolName.SHIPMENT_EVENTS),
    CaseCategory.DELIVERED_NOT_RECEIVED: (ToolName.ORDER, ToolName.SHIPMENTS, ToolName.SHIPMENT_EVENTS,
                                       ToolName.DELIVERY_EVIDENCE),
    CaseCategory.INCORRECT_OR_DAMAGED_PRODUCT: (ToolName.ORDER, ToolName.ITEMS, ToolName.SHIPMENTS),
}


class SnapshotTools:
    """Bound to one supplied order snapshot. No IDs, network calls, DB writes or arbitrary commands."""

    def __init__(self, snapshot: CaseSnapshot):
        self.snapshot = snapshot
        self.handlers = {
            ToolName.ORDER: self._order,
            ToolName.ITEMS: self._items,
            ToolName.SHIPMENTS: self._shipments,
            ToolName.SHIPMENT_EVENTS: self._events,
            ToolName.DELIVERY_EVIDENCE: self._delivery,
        }

    def execute(self, tool: ToolName):
        return self.handlers[tool]()

    def _order(self):
        order = self.snapshot.order
        return [(order.id, f"Order {order.order_number}: status={order.status}, placed={order.placed_at.isoformat()}.")]

    def _items(self):
        return [(i.id, f"Order line: SKU={i.sku}, product={i.product_name}, ordered quantity={i.quantity}.")
                for i in self.snapshot.items]

    def _shipments(self):
        return [(s.id, f"Shipment status={s.status}, expected={s.expected_delivery_at.isoformat() if s.expected_delivery_at else 'unknown'}, "
                 f"delivered={s.delivered_at.isoformat() if s.delivered_at else 'not recorded'}.")
                for s in self.snapshot.shipments]

    def _events(self):
        result = []
        for s in self.snapshot.shipments:
            if s.events:
                latest = max(s.events, key=lambda e: (e.occurred_at, str(e.id)))
                # Do not send potentially sensitive carrier free text to Groq.
                result.append((latest.id, f"Shipment {s.id}: latest event={latest.event_type} at "
                               f"{latest.occurred_at.isoformat()}; delivered scan exists="
                               f"{any(e.event_type == 'DELIVERED' for e in s.events)}."))
        return result

    def _delivery(self):
        return [(s.id, f"Shipment {s.id}: delivery proof field "
                 f"{'present (content not independently verified)' if s.delivery_evidence else 'missing'}.")
                for s in self.snapshot.shipments]


class OrderInvestigationAgent:
    def run(self, request: InvestigationRequest, classification: ClassificationDraft,
            *, now: datetime | None = None) -> EvidenceReport:
        now = now or datetime.now(timezone.utc)
        snapshot = request.snapshot
        registry = SnapshotTools(snapshot)
        selected = set(classification.selected_tools) | set(REQUIRED_TOOLS[request.category])
        tools = [tool for tool in ToolName if tool in selected]
        facts = []
        for tool in tools:
            for record_id, summary in registry.execute(tool):
                facts.append(EvidenceFact(evidence_id=f"E{len(facts)+1}", tool=tool,
                                          source_id=record_id, summary=summary))

        findings, missing, blockers = [], [], []
        supporting_groups = []

        def group(shipment, required):
            references = []
            latest = max(shipment.events, key=lambda e: (e.occurred_at, str(e.id))) if shipment.events else None
            source_by_tool = {ToolName.SHIPMENTS: shipment.id, ToolName.DELIVERY_EVIDENCE: shipment.id,
                              ToolName.SHIPMENT_EVENTS: latest.id if latest else None}
            for tool in required:
                ids = [f.evidence_id for f in facts if f.tool == tool and f.source_id == source_by_tool[tool]]
                if not ids:
                    return []
                references.extend(ids)
            return references

        if classification.category != request.category:
            blockers.append("Classifier and declared case category disagree; analyst must verify category.")
        if snapshot.order.status == "CANCELLED":
            blockers.append("Order is cancelled; manual assessment is required.")
        if not snapshot.shipments:
            blockers.append("No shipment records were supplied.")
        if snapshot.order.placed_at > now or any(
            (s.delivered_at and s.delivered_at > now) or any(e.occurred_at > now for e in s.events)
            for s in snapshot.shipments
        ):
            blockers.append("Order or shipment contains future event timestamps; check the snapshot.")

        if any((s.status == "DELIVERED") != (s.delivered_at is not None) for s in snapshot.shipments):
            blockers.append("Shipment status and delivery timestamp disagree.")
        if any(s.status != "DELIVERED" and any(e.event_type == "DELIVERED" for e in s.events)
               for s in snapshot.shipments):
            blockers.append("Tracking history and shipment delivery status disagree.")

        if request.category == CaseCategory.DELAYED_SHIPMENT:
            overdue = [s for s in snapshot.shipments
                       if s.status != "DELIVERED" and s.expected_delivery_at
                       and s.expected_delivery_at < now and s.delivered_at is None]
            if overdue:
                findings.append(f"{len(overdue)} undelivered shipment(s) are past the expected delivery time.")
                supporting_groups.extend(group(s, (ToolName.SHIPMENTS, ToolName.SHIPMENT_EVENTS)) for s in overdue)
                if any(not s.events for s in overdue):
                    blockers.append("Tracking history is missing for an overdue shipment.")
            else:
                blockers.append("Snapshot does not establish an overdue undelivered shipment.")
            if any(s.expected_delivery_at is None for s in snapshot.shipments):
                missing.append("Expected delivery timestamp is missing for at least one shipment.")
            missing.append("Current carrier confirmation or updated delivery estimate is still needed.")

        elif request.category == CaseCategory.DELIVERED_NOT_RECEIVED:
            delivered = [s for s in snapshot.shipments if s.status == "DELIVERED" and s.delivered_at]
            if not delivered:
                blockers.append("No delivered shipment with delivery timestamp was supplied.")
            else:
                findings.append("Shipment record indicates delivery; customer reports non-receipt (unverified claim).")
                supporting_groups.extend(group(s, (ToolName.SHIPMENTS, ToolName.SHIPMENT_EVENTS,
                                                   ToolName.DELIVERY_EVIDENCE)) for s in delivered)
                if any(not any(e.event_type == "DELIVERED" for e in s.events) for s in delivered):
                    blockers.append("Delivered tracking event is missing.")
                if any(not s.delivery_evidence for s in delivered):
                    blockers.append("Delivery proof is missing; manual review is required.")
            missing.append("Actual recipient and delivery location are not independently verified.")

        else:
            if not snapshot.items:
                blockers.append("No order lines were supplied for product comparison.")
            else:
                findings.append(f"{len(snapshot.items)} order line(s) available for comparison with the reported issue.")
            if not any(s.status == "DELIVERED" and s.delivered_at for s in snapshot.shipments):
                blockers.append("No delivered shipment with delivery timestamp was supplied.")
            else:
                supporting_groups.extend(group(s, (ToolName.SHIPMENTS,)) for s in snapshot.shipments
                                         if s.status == "DELIVERED" and s.delivered_at)
            missing.append("The actual received item or its condition is not verified; supporting evidence is needed.")

        return EvidenceReport(snapshot_source="SUPPLIED_SNAPSHOT", executed_tools=tools, facts=facts,
                              findings=findings, missing_information=list(dict.fromkeys(missing + blockers)),
                              blockers=blockers, supporting_groups=[g for g in supporting_groups if g], as_of=now)
