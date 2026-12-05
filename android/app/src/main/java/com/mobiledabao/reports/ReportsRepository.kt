package com.mobiledabao.reports

import com.mobiledabao.core.model.FeatureAvailabilityState

enum class ReportExportFormat {
    JSON,
    HTML,
    PDF
}

data class ReportsModuleState(
    val status: FeatureAvailabilityState = FeatureAvailabilityState.NOT_IMPLEMENTED,
    val supportedFormatsPlanned: List<ReportExportFormat> = ReportExportFormat.entries,
    val note: String = "Evidence-based JSON, HTML, and PDF report generation is scheduled for Milestone 8."
)

class ReportsRepository {
    val state = ReportsModuleState()
}
