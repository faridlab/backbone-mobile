package id.startapp.infrastructure.sync

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import id.startapp.AppDatabase
import id.startapp.infrastructure.network.ConnectivityMonitor
import id.startapp.infrastructure.network.ConnectivityStatus
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow

actual fun createInMemoryDriver(): SqlDriver =
    JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { AppDatabase.Schema.create(it) }

// The real monitor needs an Android Context, which plain JVM tests do not have.
actual fun createOnlineConnectivityMonitor(): ConnectivityMonitor = mockk {
    every { status } returns MutableStateFlow(ConnectivityStatus.ONLINE)
}
