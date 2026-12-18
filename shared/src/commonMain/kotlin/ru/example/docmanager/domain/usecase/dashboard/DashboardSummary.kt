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

package ru.example.docmanager.domain.usecase.dashboard

import kotlinx.datetime.LocalDate

data class DashboardSummary(
    val projectName: String,
    val version: String,
    val author: String,
    val creationDate: LocalDate,
    val documentTypesCount: Int,
    val documentsCount: Int,
    val referenceTypesCount: Int,
    val referencesCount: Int
)