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

import ru.example.docmanager.data.database.DatabaseManager
import ru.example.docmanager.data.repositories.MetadataRepository
import ru.example.docmanager.data.repositories.documents.BaseDocumentRepository
import ru.example.docmanager.data.repositories.documents.DocumentRepository
import ru.example.docmanager.data.repositories.references.BaseReferenceRepository
import ru.example.docmanager.data.repositories.references.ReferenceRepository
import ru.example.docmanager.domain.document.DocumentType
import ru.example.docmanager.domain.reference.ReferenceType

class GetDashboardSummaryUseCase(
    private val metadataRepository: MetadataRepository,
    private val databaseManager: DatabaseManager,
    private val documentRepositories: Map<DocumentType, BaseDocumentRepository>,
    private val referenceRepositories: Map<ReferenceType, BaseReferenceRepository>
) {
    suspend operator fun invoke(): DashboardSummary {
        val metadata = metadataRepository.getMetadata()

        val documentTypesCount: Int
        val documentsCount: Int
        val referenceTypesCount: Int
        val referencesCount: Int

        if (databaseManager.isInitialized()) {
            documentTypesCount = documentRepositories.size
            documentsCount = documentRepositories.values.sumOf { repository ->
                when (repository) {
                    is DocumentRepository<*> -> repository.getAllDocuments().size
                    else -> 0
                }
            }
            referenceTypesCount = referenceRepositories.size
            referencesCount = referenceRepositories.values.sumOf { repository ->
                when (repository) {
                    is ReferenceRepository<*> -> repository.getItems().size
                    else -> 0
                }
            }
        } else {
            documentTypesCount = 0
            documentsCount = 0
            referenceTypesCount = 0
            referencesCount = 0
        }

        return DashboardSummary(
            projectName = metadata.name,
            version = metadata.version,
            author = metadata.author,
            creationDate = metadata.creationDate,
            documentTypesCount = documentTypesCount,
            documentsCount = documentsCount,
            referenceTypesCount = referenceTypesCount,
            referencesCount = referencesCount
        )
    }
}