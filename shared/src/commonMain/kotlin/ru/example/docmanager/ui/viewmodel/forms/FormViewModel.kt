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

package ru.example.docmanager.ui.viewmodel.forms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import docmanager.shared.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import ru.example.docmanager.data.repositories.documents.DocumentRepository
import ru.example.docmanager.domain.document.Document
import ru.example.docmanager.domain.document.DocumentProcessor


abstract class FormViewModel<T : Document, S : FormState<T>>(
    val repository: DocumentRepository<T>,
    val documentName: StringResource,
    val documentResource: StringResource,
    val documentProcessor: DocumentProcessor,
) : ViewModel() {

    abstract val uiState: StateFlow<S>

    protected val _events = MutableSharedFlow<FormEvent>()
    val events: Flow<FormEvent> = _events.asSharedFlow()

    abstract fun onInit(
        document: Document? = null,
    )

    abstract fun setLoading(loading: Boolean)

    private suspend fun documentFromStateOrReportError(): T? {
        var errorMessage: String? = null
        val document = uiState.value.toDocument { errorMessage = it }
        if (document == null) {
            _events.emit(
                FormEvent.Error(
                    errorMessage ?: getString(Res.string.form_error_empty_required)
                )
            )
        }
        return document
    }

    fun onSaveDocument() {
        viewModelScope.launch {
            setLoading(true)
            try {
                val document = documentFromStateOrReportError() ?: return@launch
                if (uiState.value.isEditing) {
                    repository.updateDocument(document)
                    _events.emit(FormEvent.DocumentUpdated)
                } else {
                    _events.emit(FormEvent.DocumentSaved(repository.createDocument(document)))
                }
                _events.emit(FormEvent.Status(getString(Res.string.form_saved)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(FormEvent.Error(getString(Res.string.form_error_failed_saving)))
            } finally {
                setLoading(false)
            }
        }
    }

    fun onSaveAsNewDocument() {
        viewModelScope.launch {
            setLoading(true)
            try {
                val document = documentFromStateOrReportError() ?: return@launch
                val newDocument = repository.createDocument(document)
                _events.emit(FormEvent.Status(getString(Res.string.form_saved_as_new)))
                _events.emit(FormEvent.DocumentSaved(newDocument))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(FormEvent.Error(getString(Res.string.form_error_failed_saving)))
            } finally {
                setLoading(false)
            }
        }
    }

    fun onDeleteDocument() {
        viewModelScope.launch {
            setLoading(true)
            try {
                val docId = uiState.value.documentId ?: return@launch
                repository.deleteDocument(docId)
                _events.emit(FormEvent.Status(getString(Res.string.form_deleted)))
                _events.emit(FormEvent.DocumentDeleted)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(FormEvent.Error(getString(Res.string.form_error_failed_deleting)))
            } finally {
                setLoading(false)
            }
        }
    }

    fun onExportToFile() {
        viewModelScope.launch {
            setLoading(true)
            try {
                val document = documentFromStateOrReportError() ?: return@launch
                documentProcessor.processSave(
                    documentName = getString(
                        Res.string.common_document_with_number,
                        getString(documentName), uiState.value.number
                    ),
                    documentResourceFile = getString(documentResource),
                    document = document,
                    onFailure = { msg ->
                        viewModelScope.launch {
                            _events.emit(FormEvent.Error(msg))
                        }
                    },
                    onSuccess = { s ->
                        viewModelScope.launch {
                            _events.emit(FormEvent.Status(s))
                            _events.emit(FormEvent.DocumentExported)
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.emit(
                    FormEvent.Error(
                        if (e.message != null)
                            getString(
                                Res.string.form_error_failed_exporting_details,
                                e.message!!
                            )
                        else getString(Res.string.form_error_failed_exporting)
                    )
                )
            } finally {
                setLoading(false)
            }
        }
    }

    fun onPrintDocument() {
        viewModelScope.launch {
            setLoading(true)
            try {
                val document = documentFromStateOrReportError() ?: return@launch
                documentProcessor.processPrint(
                    documentName = getString(
                        Res.string.common_document_with_number,
                        getString(documentName), uiState.value.number
                    ),
                    documentResourceFile = getString(documentResource),
                    document = document,
                    onFailure = { msg ->
                        viewModelScope.launch {
                            _events.emit(FormEvent.Error(msg))
                        }
                    },
                    onSuccess = { s ->
                        viewModelScope.launch {
                            _events.emit(FormEvent.Status(s))
                            _events.emit(FormEvent.DocumentPrinted)
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _events.emit(FormEvent.Error(getString(Res.string.form_error_failed_printing)))
            } finally {
                setLoading(false)
            }
        }
    }
}