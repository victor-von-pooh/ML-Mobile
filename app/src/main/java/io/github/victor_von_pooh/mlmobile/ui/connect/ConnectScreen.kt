package io.github.victor_von_pooh.mlmobile.ui.connect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * 殻とつなぐ画面.
 *
 * 今は上の帯のアプリの名前と見出しだけを出す. 殻が出す QR コードを読んでつなぐ操作は後で足す.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.app_name)) })
        },
    ) { innerPadding ->
        // innerPadding は上の帯と端末の帯の分の余白. 中身がその下に隠れないように使う
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.connect_title),
                style = MaterialTheme.typography.headlineMedium,
                // 読み上げで見出しとして扱う (見出しの間を飛んで読めるようにする)
                modifier = Modifier.semantics { heading() },
            )
        }
    }
}

/** Android Studio で画面の見た目を確かめるための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun ConnectScreenPreview() {
    MLMobileTheme {
        ConnectScreen()
    }
}
