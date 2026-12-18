/*
 * Copyright (c) 2026 Andrew Z.
 * docmanager — a scalable document management system.
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License v3.0.
 *
 * Distributed WITHOUT ANY WARRANTY. See the GNU General Public License
 * for more details: <https://gnu.org>
 */

package ru.example.docmanager.ui.viewmodel.start

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import docmanager.shared.generated.resources.Res
import docmanager.shared.generated.resources.start_error_load_stats
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.getString
import ru.example.docmanager.domain.usecase.dashboard.GetDashboardSummaryUseCase

class StartViewModel(
    private val getDashboardSummary: GetDashboardSummaryUseCase
) : ViewModel() {

    val uiState: StateFlow<StartUiState>
        field = MutableStateFlow(StartUiState())

    init {
        loadStats()
    }

    fun refresh() {
        viewModelScope.launch {
            uiState.update { it.copy(isRefreshing = true) }
            loadStats()
        }
    }

    private fun loadStats() {
        viewModelScope.launch {
            try {
                val summary = getDashboardSummary()

                uiState.value = StartUiState(
                    projectName = summary.projectName,
                    version = summary.version,
                    author = summary.author,
                    creationDate = summary.creationDate,
                    documentTypesCount = summary.documentTypesCount,
                    documentsCount = summary.documentsCount,
                    referenceTypesCount = summary.referenceTypesCount,
                    referencesCount = summary.referencesCount,
                    isLoading = false,
                    isRefreshing = false
                )
            } catch (e: Exception) {
                if (e is CancellationException) {
                    ensureActive()
                }
                uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = e.localizedMessage ?: getString(Res.string.start_error_load_stats)
                    )
                }
            }
        }
    }
}
