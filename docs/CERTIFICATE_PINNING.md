# Certificate pinning

The skeleton does not pin certificates. HTTPS already checks the server against the device's trusted
authorities, and a pin that is out of date locks every user out until they update the app. Add pinning only
when an app's threat model asks for it, and use the platform's own settings rather than Kotlin code. Both
settings apply to the Ktor engines used here.

Pin at least two keys, the current one and a backup kept offline, and plan the app release before the
certificate changes.

**Android**, in `android/src/main/res/xml/network_security_config.xml`:

```xml
<domain-config>
    <domain includeSubdomains="true">api.example.com</domain>
    <pin-set expiration="2027-12-31">
        <pin digest="SHA-256">BASE64_OF_CURRENT_KEY=</pin>
        <pin digest="SHA-256">BASE64_OF_BACKUP_KEY=</pin>
    </pin-set>
</domain-config>
```

After the `expiration` date Android stops checking the pins.

**iOS**, in `ios/iosApp/Info.plist` under `NSAppTransportSecurity`:

```xml
<key>NSPinnedDomains</key>
<dict>
    <key>api.example.com</key>
    <dict>
        <key>NSIncludesSubdomains</key>
        <true/>
        <key>NSPinnedLeafIdentities</key>
        <array>
            <dict>
                <key>SPKI-SHA256-BASE64</key>
                <string>BASE64_OF_CURRENT_KEY=</string>
            </dict>
            <dict>
                <key>SPKI-SHA256-BASE64</key>
                <string>BASE64_OF_BACKUP_KEY=</string>
            </dict>
        </array>
    </dict>
</dict>
```

Requests are not signed with a shared secret either: a secret shipped inside an app can be extracted, so it
would not prove who sent the request.
