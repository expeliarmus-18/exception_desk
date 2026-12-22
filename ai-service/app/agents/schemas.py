from datetime import datetime
from enum import StrEnum
from typing import Literal
from uuid import UUID

from pydantic import AwareDatetime, BaseModel, ConfigDict, Field, model_validator
from pydantic.alias_generators import to_camel

from app.rag.schemas import PolicyCategory, RetrievalHit, StrictModel


class CaseCategory(StrEnum):
    DELAYED_SHIPMENT = "DELAYED_SHIPMENT"
    DELIVERED_NOT_RECEIVED = "DELIVERED_NOT_RECEIVED"
    INCORRECT_OR_DAMAGED_PRODUCT = "INCORRECT_OR_DAMAGED_PRODUCT"


class ToolName(StrEnum):
    ORDER = "order"
    ITEMS = "items"
    SHIPMENTS = "shipments"
    SHIPMENT_EVENTS = "shipment_events"
    DELIVERY_EVIDENCE = "delivery_evidence"


class Action(StrEnum):
    CHECK_CARRIER_STATUS = "CHECK_CARRIER_STATUS"
    REQUEST_CARRIER_INVESTIGATION = "REQUEST_CARRIER_INVESTIGATION"
    REQUEST_PRODUCT_EVIDENCE = "REQUEST_PRODUCT_EVIDENCE"
    MANUAL_REVIEW = "MANUAL_REVIEW"


class SnapshotModel(BaseModel):
    # These aliases match the existing Java OrderDetail JSON exactly.
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True,
                              alias_generator=to_camel, populate_by_name=True)


class OrderSnapshot(SnapshotModel):
    id: UUID
    order_number: str = Field(min_length=1, max_length=80)
    customer_reference: str = Field(max_length=120)
    status: Literal["PLACED", "SHIPPED", "DELIVERED", "CANCELLED"]
    currency: str = Field(min_length=3, max_length=3)
    placed_at: AwareDatetime


class ItemSnapshot(SnapshotModel):
    id: UUID
    sku: str = Field(min_length=1, max_length=100)
    product_name: str = Field(min_length=1, max_length=200)
    quantity: int = Field(ge=1)
    unit_price: float = Field(ge=0, allow_inf_nan=False)


ShipmentStatus = Literal["PENDING", "IN_TRANSIT", "DELIVERED", "EXCEPTION"]


class EventSnapshot(SnapshotModel):
    id: UUID
    event_type: ShipmentStatus
    description: str = Field(max_length=500)
    occurred_at: AwareDatetime


class ShipmentSnapshot(SnapshotModel):
    id: UUID
    tracking_number: str = Field(max_length=120)
    carrier: str = Field(max_length=120)
    status: ShipmentStatus
    expected_delivery_at: AwareDatetime | None
    delivered_at: AwareDatetime | None
    delivery_evidence: str | None = Field(max_length=2000)
    events: list[EventSnapshot] = Field(max_length=25)


class CaseSnapshot(SnapshotModel):
    order: OrderSnapshot
    items: list[ItemSnapshot] = Field(max_length=20)
    shipments: list[ShipmentSnapshot] = Field(max_length=5)
    total_amount: float = Field(ge=0, allow_inf_nan=False)


class InvestigationRequest(StrictModel):
    investigation_id: UUID
    case_id: UUID
    order_id: UUID
    category: CaseCategory
    description: str = Field(min_length=1, max_length=2000)
    snapshot: CaseSnapshot

    @model_validator(mode="after")
    def match_scope(self):
        if self.order_id != self.snapshot.order.id:
            raise ValueError("Snapshot order must match investigation order_id")
        ids = [i.id for i in self.snapshot.items] + [s.id for s in self.snapshot.shipments]
        ids += [e.id for s in self.snapshot.shipments for e in s.events]
        if len(ids) != len(set(ids)):
            raise ValueError("Snapshot contains duplicate record IDs")
        return self


class ClassificationDraft(StrictModel):
    """All output keys required; enum tool selection, no model-provided IDs."""
    category: CaseCategory
    summary: str
    selected_tools: list[ToolName]

    @model_validator(mode="after")
    def bound_output(self):
        if not self.summary or len(self.summary) > 600 or len(self.selected_tools) > 5:
            raise ValueError("Classification output exceeds bounds")
        return self


class ResolutionDraft(StrictModel):
    action: Action
    summary: str
    rationale: str
    evidence_ids: list[str]
    policy_chunk_ids: list[str]
    missing_information: list[str]

    @model_validator(mode="after")
    def bound_output(self):
        if not self.summary or len(self.summary) > 600 or not self.rationale or len(self.rationale) > 1600:
            raise ValueError("Resolution explanation exceeds bounds")
        if (len(self.evidence_ids) > 12 or len(self.policy_chunk_ids) > 4
                or len(self.missing_information) > 8
                or any(not x or len(x) > 250 for x in self.missing_information)
                or any(len(x) > 64 for x in self.evidence_ids + self.policy_chunk_ids)):
            raise ValueError("Resolution references exceed bounds")
        return self


class EvidenceFact(StrictModel):
    evidence_id: str
    tool: ToolName
    source_id: UUID
    summary: str


class EvidenceReport(StrictModel):
    snapshot_source: Literal["SUPPLIED_SNAPSHOT"]
    executed_tools: list[ToolName]
    facts: list[EvidenceFact]
    findings: list[str]
    missing_information: list[str]
    blockers: list[str]
    supporting_groups: list[list[str]]
    as_of: datetime


class Recommendation(StrictModel):
    action: Action
    summary: str
    rationale: str
    evidence_ids: list[str]
    policy_chunk_ids: list[str]
    missing_information: list[str]
    source: Literal["GROQ", "GUARDRAIL"]


class StageTrace(StrictModel):
    agent: str
    status: Literal["COMPLETED", "GUARDRAIL"]
    duration_ms: int
    llm_calls: int


class InvestigationResult(StrictModel):
    investigation_id: UUID
    case_id: UUID
    order_id: UUID
    category: CaseCategory
    provider: Literal["groq"]
    model: str
    classification: ClassificationDraft
    evidence: EvidenceReport
    policies: list[RetrievalHit]
    recommendation: Recommendation
    guardrail_reasons: list[str]
    trace: list[StageTrace]
    llm_calls: int
    requires_human_approval: Literal[True] = True
