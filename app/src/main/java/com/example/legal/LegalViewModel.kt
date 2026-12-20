/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.legal

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class LegalUiState(
    val identity: TolbdBrandIdentity,
    val versionDetails: AppVersionDetails,
    val menuSections: List<LegalSection>,
    val ownershipNotice: String,
    val copyrightSections: List<LegalDocumentSection>,
    val termsSections: List<LegalDocumentSection>,
    val privacySections: List<LegalDocumentSection>,
    val allLicenses: List<OpenSourceLibraryNotice>,
    val licenseSearchQuery: String = "",
    val filteredLicenses: List<OpenSourceLibraryNotice> = allLicenses
)

@HiltViewModel
class LegalViewModel @Inject constructor(
    private val repository: LegalRepository
) : androidx.lifecycle.ViewModel() {

    private val allLicenses = repository.getOpenSourceNotices()

    private val _uiState = MutableStateFlow(
        LegalUiState(
            identity = repository.getBrandIdentity(),
            versionDetails = repository.getVersionDetails(),
            menuSections = repository.getLegalMenuSections(),
            ownershipNotice = repository.getOfficialOwnershipNotice(),
            copyrightSections = repository.getCopyrightSections(),
            termsSections = repository.getTermsAndConditionsSections(),
            privacySections = repository.getPrivacyPolicySections(),
            allLicenses = allLicenses,
            filteredLicenses = allLicenses
        )
    )
    val uiState: StateFlow<LegalUiState> = _uiState.asStateFlow()

    fun updateLicenseQuery(query: String) {
        val trimmed = query.trim().lowercase()
        _uiState.update { state ->
            val matches = if (trimmed.isEmpty()) {
                state.allLicenses
            } else {
                state.allLicenses.filter { lib ->
                    lib.name.lowercase().contains(trimmed) ||
                        lib.group.lowercase().contains(trimmed) ||
                        lib.licenseName.lowercase().contains(trimmed) ||
                        lib.copyrightHolder.lowercase().contains(trimmed)
                }
            }
            state.copy(
                licenseSearchQuery = query,
                filteredLicenses = matches
            )
        }
    }

    fun buildContactMailto(subject: String, message: String): String {
        return TolbdBrandConfig.buildMailtoUri(
            subject = subject.ifBlank { "TOLBD App Inquiry" },
            body = message
        )
    }
}
