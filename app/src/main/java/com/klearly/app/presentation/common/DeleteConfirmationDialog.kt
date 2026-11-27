package com.klearly.app.presentation.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.klearly.app.R

/**
 * Confirms an irreversible product delete before either entry point (the
 * list's swipe-revealed delete icon or the form's Delete action) fires the
 * request. Both
 * actions disable while [isDeleting], the confirm action shows a progress
 * indicator in place of its label, and [onDismiss] is not called while
 * [isDeleting] so a back press or outside tap can't abandon an in-flight
 * request's dialog.
 */
@Composable
fun DeleteConfirmationDialog(
    productName: String,
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        title = { Text(stringResource(R.string.product_delete_dialog_title)) },
        text = { Text(stringResource(R.string.product_delete_dialog_message, productName)) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !isDeleting) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(stringResource(R.string.common_delete))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isDeleting) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun DeleteConfirmationDialogPreview() {
    MaterialTheme {
        DeleteConfirmationDialog(
            productName = "Headset",
            isDeleting = false,
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun DeleteConfirmationDialogDeletingPreview() {
    MaterialTheme {
        DeleteConfirmationDialog(
            productName = "Headset",
            isDeleting = true,
            onConfirm = {},
            onDismiss = {},
        )
    }
}
