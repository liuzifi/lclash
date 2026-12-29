package com.lclash.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lclash.app.ui.LocalStrings

@Composable
internal fun SearchableHeader(
    title: String,
    searching: Boolean,
    onSearchingChange: (Boolean) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val strings = LocalStrings.current
    val hint = strings["common.search"]
    val close = {
        onQueryChange("")
        onSearchingChange(false)
    }
    BackHandler(enabled = searching, onBack = close)
    if (!searching) {
        ScreenHeader(title = title, actions = {
            IconButton(onClick = { onSearchingChange(true) }) { Icon(Icons.Rounded.Search, hint) }
            actions()
        })
        return
    }

    HeaderSearchField(query, onQueryChange, close)
}

@Composable
internal fun HeaderSearchField(query: String, onQueryChange: (String) -> Unit, close: () -> Unit) {
    val focus = remember { FocusRequester() }
    AppSearchField(query, onQueryChange, Modifier.padding(top = 6.dp, bottom = 4.dp).focusRequester(focus), close)
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun AppSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    close: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        placeholder = { Text(strings["common.search"]) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (close == null && query.isEmpty()) null else ({
            IconButton(onClick = close ?: { onQueryChange("") }) {
                Icon(Icons.Rounded.Close, strings[if (close == null) "common.clearSearch" else "common.close"])
            }
        }),
        shape = MaterialTheme.shapes.large,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerLow,
            unfocusedContainerColor = colors.surfaceContainerLow,
            focusedBorderColor = colors.primary,
            unfocusedBorderColor = colors.outlineVariant,
        ),
    )
}
