package id.startapp.infrastructure.sync

import app.cash.sqldelight.db.SqlDriver
import id.startapp.infrastructure.network.ConnectivityMonitor

/** A driver for a new, empty in-memory database with the app's schema. */
expect fun createInMemoryDriver(): SqlDriver

/** A connectivity monitor that reports being online. */
expect fun createOnlineConnectivityMonitor(): ConnectivityMonitor
