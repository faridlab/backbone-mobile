package id.startapp.infrastructure.sync

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.inMemoryDriver
import id.startapp.AppDatabase
import id.startapp.infrastructure.network.ConnectivityMonitor

actual fun createInMemoryDriver(): SqlDriver = inMemoryDriver(AppDatabase.Schema)

actual fun createOnlineConnectivityMonitor(): ConnectivityMonitor = ConnectivityMonitor()
