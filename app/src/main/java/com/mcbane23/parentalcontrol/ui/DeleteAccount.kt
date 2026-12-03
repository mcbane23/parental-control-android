package com.mcbane23.parentalcontrol.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** What deleting the account means for the parent about to do it, in words. */
object DeleteAccount {
    const val TEXT_NO_FAMILY =
        "This deletes your sign-in for this app. You are not in a family, so there is nothing else to delete."

    /**
     * @param owner the main parent, whose family is deleted along with the account
     * @param children how many child phones the family has
     * @param otherParents how many parents it has besides this one
     */
    fun text(familyName: String, owner: Boolean, children: Int, otherParents: Int): String {
        if (!owner) {
            return "This removes you from the family \"$familyName\" and deletes your sign-in for this app. " +
                "The family and its child phones stay as they are for the other parents."
        }
        val phones = when (children) {
            0 -> ""
            1 -> " Its child phone is no longer supervised: limits, blocked apps and uninstall protection stop."
            else -> " Its $children child phones are no longer supervised: limits, blocked apps and uninstall protection stop."
        }
        val parents = when (otherParents) {
            0 -> ""
            1 -> " The other parent loses access too."
            else -> " The $otherParents other parents lose access too."
        }
        return "This deletes the family \"$familyName\" for everyone, with all usage, locations, alerts, " +
            "limits, groups and zones, and your sign-in for this app.$phones$parents"
    }
}

@Composable
fun DeleteAccountButton(enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text("Delete account and data", color = if (enabled) MaterialTheme.colorScheme.error else Color.Unspecified)
    }
}

@Composable
fun DeleteAccountDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete account and data?") },
        text = {
            Text("$text\n\nThis cannot be undone. You will be asked to choose your Google account once more to confirm.")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
