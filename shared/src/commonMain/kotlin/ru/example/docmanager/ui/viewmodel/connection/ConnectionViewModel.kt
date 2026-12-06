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

package ru.example.docmanager.ui.viewmodel.connection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import docmanager.shared.generated.resources.Res
import docmanager.shared.generated.resources.connection_error_failed
import docmanager.shared.generated.resources.connection_error_url_driver_empty
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.getString
import ru.example.docmanager.data.database.DatabaseDriver
import ru.example.docmanager.data.database.DatabaseManager
import ru.example.docmanager.data.database.defaultH2JdbcUrl
import ru.example.docmanager.data.database.defaultPostgresJdbcUrl

class ConnectionViewModel(
    private val databaseManager: DatabaseManager
) : ViewModel() {
    companion object {
        fun formatPostgresJdbcUrl(ip: String): String {
            val trimmed = ip.trim()
            if (trimmed.isEmpty()) return ""
            if (trimmed.startsWith("jdbc:postgresql://")) return trimmed
            return if (trimmed.contains(':') || trimmed.contains('/')) {
                if (trimmed.contains('/')) {
                    "jdbc:postgresql://$trimmed"
                } else {
                    "jdbc:postgresql://$trimmed/new_project"
                }
            } else {
                "jdbc:postgresql://$trimmed:5432/new_project"
            }
        }
    }

    val uiState: StateFlow<ConnectionUiState>
        field = MutableStateFlow(
            ConnectionUiState(
                connectionType = ConnectionType.LOCAL,
                driver = DatabaseDriver.H2.driverClassName,
                jdbcUrl = defaultH2JdbcUrl
            )
        )

    fun onConnectionTypeChanged(type: ConnectionType) {
        uiState.value = when (type) {
            ConnectionType.LOCAL -> uiState.value.copy(
                connectionType = type,
                driver = DatabaseDriver.H2.driverClassName,
                jdbcUrl = defaultH2JdbcUrl
            )

            ConnectionType.REMOTE -> {
                val ip = uiState.value.ip.ifBlank { "localhost" }
                uiState.value.copy(
                    connectionType = type,
                    ip = ip,
                    driver = DatabaseDriver.POSTGRESQL.driverClassName,
                    jdbcUrl = formatPostgresJdbcUrl(ip)
                )
            }

            ConnectionType.OTHER -> {
                val driver = uiState.value.driver.ifBlank { DatabaseDriver.POSTGRESQL.driverClassName }
                val jdbcUrl = uiState.value.jdbcUrl.ifBlank {
                    if (driver == DatabaseDriver.H2.driverClassName) {
                        defaultH2JdbcUrl
                    } else {
                        defaultPostgresJdbcUrl
                    }
                }
                uiState.value.copy(
                    connectionType = type,
                    driver = driver,
                    jdbcUrl = jdbcUrl
                )
            }
        }
    }

    fun onIpChanged(newValue: String) {
        uiState.value = uiState.value.copy(
            ip = newValue,
            jdbcUrl = if (uiState.value.connectionType == ConnectionType.REMOTE) {
                formatPostgresJdbcUrl(newValue)
            } else {
                uiState.value.jdbcUrl
            }
        )
    }

    fun onJdbcUrlChanged(newValue: String) {
        uiState.value = uiState.value.copy(jdbcUrl = newValue)
    }

    fun onDriverChanged(newValue: String) {
        val updatedUrl = if (uiState.value.connectionType == ConnectionType.OTHER) {
            when (newValue) {
                DatabaseDriver.H2.driverClassName if uiState.value.jdbcUrl.startsWith("jdbc:postgresql:") -> {
                    defaultH2JdbcUrl
                }

                DatabaseDriver.POSTGRESQL.driverClassName if uiState.value.jdbcUrl.startsWith("jdbc:h2:") -> {
                    defaultPostgresJdbcUrl
                }

                else -> {
                    uiState.value.jdbcUrl
                }
            }
        } else {
            uiState.value.jdbcUrl
        }
        uiState.value = uiState.value.copy(
            driver = newValue,
            jdbcUrl = updatedUrl
        )
    }

    fun onUsernameChanged(newValue: String) {
        uiState.value = uiState.value.copy(username = newValue)
    }

    fun onPasswordChanged(newValue: String) {
        uiState.value = uiState.value.copy(password = newValue)
    }

    fun connect(
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            runCatching {
                val state = uiState.value
                val effectiveJdbcUrl = when (state.connectionType) {
                    ConnectionType.LOCAL -> defaultH2JdbcUrl
                    ConnectionType.REMOTE -> formatPostgresJdbcUrl(state.ip)
                    ConnectionType.OTHER -> state.jdbcUrl
                }
                val effectiveDriver = when (state.connectionType) {
                    ConnectionType.LOCAL -> DatabaseDriver.H2.driverClassName
                    ConnectionType.REMOTE -> DatabaseDriver.POSTGRESQL.driverClassName
                    ConnectionType.OTHER -> state.driver
                }

                if (effectiveJdbcUrl.isBlank() || effectiveDriver.isBlank()) {
                    throw IllegalArgumentException(getString(Res.string.connection_error_url_driver_empty))
                }

                uiState.value = uiState.value.copy(isLoading = true)

                withContext(Dispatchers.IO) {
                    databaseManager.init(
                        jdbcUrl = effectiveJdbcUrl,
                        driver = effectiveDriver,
                        user = if (state.connectionType == ConnectionType.LOCAL) "" else state.username,
                        password = if (state.connectionType == ConnectionType.LOCAL) "" else state.password,
                    )
                }
            }.onFailure {
                if (it is CancellationException) {
                    ensureActive()
                }
                uiState.value = uiState.value.copy(isLoading = false)
                onError(it.localizedMessage ?: getString(Res.string.connection_error_failed))
            }.onSuccess {
                uiState.value = uiState.value.copy(isLoading = false, isConnected = true)
                onSuccess()
            }
        }
    }
}