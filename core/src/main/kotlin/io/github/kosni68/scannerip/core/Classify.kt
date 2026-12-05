package io.github.kosni68.scannerip.core

/** Famille d'appareils, pour l'icône et le regroupement. */
enum class DeviceKind(val label: String) {
    ROUTER("Réseau"),
    COMPUTER("Ordinateurs"),
    PHONE("Téléphones et tablettes"),
    PRINTER("Imprimantes"),
    CAMERA("Caméras"),
    TV("TV et multimédia"),
    SPEAKER("Enceintes"),
    NAS("Stockage"),
    SERVER("Serveurs"),
    SMART_HOME("Domotique"),
    IOT("Objets connectés"),
    OTHER("Autres"),
}

/** Type d'appareil probable : famille et libellé (« Imprimante », « Apple TV »). */
data class DeviceHint(val kind: DeviceKind, val label: String)

/** Système d'exploitation probable et l'indice qui le désigne (« bannière SSH », « TTL 128 »). */
data class OsGuess(val name: String, val evidence: String)

private val NAS_BRANDS = listOf(
    "synology", "diskstation", "qnap", "ugreen", "asustor", "terramaster", "truenas", "unraid", "openmediavault", "readynas",
    "my cloud",
)

private val PRINTER_SERVICES = setOf(
    "_ipp._tcp", "_ipps._tcp", "_printer._tcp", "_pdl-datastream._tcp", "_uscan._tcp", "_uscans._tcp", "_scanner._tcp",
)

/**
 * Type d'appareil probable d'après tout ce qu'il annonce : identité Shelly, services
 * mDNS, fiche UPnP, ports Windows, nom donné par l'appareil (DHCP, Bonjour, NetBIOS),
 * ports ouverts, page web, du plus sûr au moins sûr.
 */
fun classify(host: Host): DeviceHint? {
    val web = host.web.joinToString(" ") { it.text }
    if (isShelly(web) || host.identity.model?.startsWith("Shelly") == true) {
        val camera = host.identity.model?.contains("Camera", ignoreCase = true) == true
        return if (camera) DeviceHint(DeviceKind.CAMERA, "Caméra Shelly") else DeviceHint(DeviceKind.IOT, "Module Shelly")
    }
    host.mdns?.let(::mdnsHint)?.let { return it }
    host.upnp?.let { upnpHint(it, strong = true) }?.let { return it }
    val ports = host.ports
    if (135 in ports || 3389 in ports || host.netbios?.mac != null) {
        return DeviceHint(DeviceKind.COMPUTER, "PC Windows")
    }
    listOfNotNull(host.hostname, host.mdns?.hostname, host.netbios?.name)
        .firstNotNullOfOrNull(::hostnameHint)?.let { return it }
    deviceHint(ports, web)?.let { return it }
    host.upnp?.let { upnpHint(it, strong = false) }?.let { return it }
    host.mdns?.let(::weakMdnsHint)?.let { return it }
    if (host.netbios != null) return DeviceHint(DeviceKind.COMPUTER, "Ordinateur ou NAS")
    return null
}

/**
 * Type d'après le nom que l'appareil donne de lui-même (« pixel-9a », « camera-entree »,
 * « DESKTOP-4F2K », « raspberrypi ») : seul son premier élément est lu, mot par mot.
 */
internal fun hostnameHint(hostname: String): DeviceHint? {
    val name = hostname.substringBefore('.').lowercase()
    val words = name.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    fun word(vararg candidates: String) = words.any { it in candidates }
    fun prefix(vararg candidates: String) = words.any { w -> candidates.any { w.startsWith(it) } }
    return when {
        prefix("camera", "ipcam", "doorbell", "sonnette", "interphone", "webcam") || word("cam") ->
            DeviceHint(DeviceKind.CAMERA, "Caméra")
        prefix("shelly") -> DeviceHint(DeviceKind.IOT, "Module Shelly")
        prefix("iphone") -> DeviceHint(DeviceKind.PHONE, "iPhone")
        prefix("ipad") -> DeviceHint(DeviceKind.PHONE, "iPad")
        prefix("pixel", "galaxy", "android", "redmi", "oneplus", "smartphone", "phone", "tablet", "tablette") ->
            DeviceHint(DeviceKind.PHONE, "Téléphone ou tablette")
        prefix("macbook", "imac", "macmini") -> DeviceHint(DeviceKind.COMPUTER, "Mac")
        prefix("desktop", "laptop", "notebook", "portable", "ordinateur", "workstation") || word("pc") ->
            DeviceHint(DeviceKind.COMPUTER, "Ordinateur")
        prefix("raspberrypi", "raspberry") || word("rpi", "pi") -> DeviceHint(DeviceKind.SERVER, "Raspberry Pi")
        prefix("alexa", "echo") -> DeviceHint(DeviceKind.SPEAKER, "Enceinte Amazon Echo")
        "googlehome" in name || "google-home" in name || prefix("nestmini", "nestaudio") ->
            DeviceHint(DeviceKind.SPEAKER, "Enceinte Google")
        prefix("sonos", "homepod") -> DeviceHint(DeviceKind.SPEAKER, "Enceinte connectée")
        prefix("chromecast", "firetv", "appletv", "bravia", "roku", "shield", "television") || word("tv") ->
            DeviceHint(DeviceKind.TV, "Téléviseur ou lecteur multimédia")
        prefix("xbox", "playstation", "nintendo") || word("ps4", "ps5") -> DeviceHint(DeviceKind.TV, "Console de jeux")
        prefix("printer", "imprimante", "epson", "brw", "canon") -> DeviceHint(DeviceKind.PRINTER, "Imprimante")
        prefix("diskstation", "synology", "qnap", "truenas", "unraid", "openmediavault") || word("nas") ->
            DeviceHint(DeviceKind.NAS, "NAS")
        prefix("homeassistant", "hassio") -> DeviceHint(DeviceKind.SMART_HOME, "Home Assistant")
        prefix("esp", "tasmota", "sonoff", "wled", "tuya") -> DeviceHint(DeviceKind.IOT, "Objet connecté")
        prefix("repeteur", "repeater", "extender", "router", "routeur", "freebox", "livebox", "bbox", "mesh") ||
            word("ap", "switch", "box") -> DeviceHint(DeviceKind.ROUTER, "Équipement réseau")
        else -> null
    }
}

/** Services mDNS qui désignent clairement un type d'appareil. */
private fun mdnsHint(mdns: MdnsInfo): DeviceHint? {
    val types = mdns.types
    val apple = mdns.appleModel?.let(::appleModelName)
    val model = mdns.model.orEmpty().lowercase()
    return when {
        "_esphomelib._tcp" in types -> DeviceHint(DeviceKind.IOT, "Module ESPHome")
        "_shelly._tcp" in types -> DeviceHint(DeviceKind.IOT, "Module Shelly")
        "_home-assistant._tcp" in types -> DeviceHint(DeviceKind.SMART_HOME, "Home Assistant")
        "_hue._tcp" in types -> DeviceHint(DeviceKind.SMART_HOME, "Pont Philips Hue")
        apple != null -> when (apple) {
            "iPhone", "iPad", "iPod touch" -> DeviceHint(DeviceKind.PHONE, apple)
            "Apple TV" -> DeviceHint(DeviceKind.TV, apple)
            "HomePod" -> DeviceHint(DeviceKind.SPEAKER, apple)
            "Apple Watch", "Apple Vision Pro" -> DeviceHint(DeviceKind.OTHER, apple)
            else -> DeviceHint(DeviceKind.COMPUTER, apple)
        }
        "_googlecast._tcp" in types ->
            if (listOf("home", "mini", "audio", "speaker").any { it in model }) {
                DeviceHint(DeviceKind.SPEAKER, "Enceinte Google")
            } else {
                DeviceHint(DeviceKind.TV, "Appareil Google Cast")
            }
        "_sonos._tcp" in types -> DeviceHint(DeviceKind.SPEAKER, "Enceinte Sonos")
        "_androidtvremote2._tcp" in types || "_androidtvremote._tcp" in types -> DeviceHint(DeviceKind.TV, "Android TV")
        "_amzn-wplay._tcp" in types -> DeviceHint(DeviceKind.TV, "Fire TV")
        types.any { it in PRINTER_SERVICES } -> DeviceHint(DeviceKind.PRINTER, "Imprimante")
        "_adisk._tcp" in types || mdns.samba -> DeviceHint(DeviceKind.NAS, "NAS ou serveur de fichiers")
        "_companion-link._tcp" in types || "_rdlink._tcp" in types -> DeviceHint(DeviceKind.OTHER, "Appareil Apple")
        "_airplay._tcp" in types -> DeviceHint(DeviceKind.TV, "Récepteur AirPlay")
        "_raop._tcp" in types -> DeviceHint(DeviceKind.SPEAKER, "Enceinte AirPlay")
        "_hap._tcp" in types || "_hap._udp" in types -> DeviceHint(DeviceKind.SMART_HOME, "Accessoire HomeKit")
        "_ewelink._tcp" in types -> DeviceHint(DeviceKind.IOT, "Module Sonoff")
        else -> null
    }
}

/** Services mDNS que proposent des appareils de types variés. */
private fun weakMdnsHint(mdns: MdnsInfo): DeviceHint? {
    val types = mdns.types
    return when {
        "_workstation._tcp" in types -> DeviceHint(DeviceKind.COMPUTER, "Ordinateur Linux")
        "_smb._tcp" in types || "_afpovertcp._tcp" in types -> DeviceHint(DeviceKind.COMPUTER, "Ordinateur ou NAS")
        "_spotify-connect._tcp" in types -> DeviceHint(DeviceKind.SPEAKER, "Enceinte connectée")
        "_ssh._tcp" in types || "_sftp-ssh._tcp" in types -> DeviceHint(DeviceKind.SERVER, "Serveur ou nano-ordinateur")
        // Les assistants vocaux et les box l'annoncent aussi : indice faible.
        "_matter._tcp" in types || "_matterc._udp" in types -> DeviceHint(DeviceKind.SMART_HOME, "Appareil Matter")
        else -> null
    }
}

/** Type d'après la fiche UPnP ; [strong] : seulement les indices sûrs. */
private fun upnpHint(upnp: UpnpInfo, strong: Boolean): DeviceHint? {
    val type = upnp.deviceType.orEmpty().lowercase()
    val maker = listOfNotNull(upnp.manufacturer, upnp.modelName, upnp.modelDescription, upnp.friendlyName)
        .joinToString(" ").lowercase()
    if (strong) {
        return when {
            "internetgatewaydevice" in type -> DeviceHint(DeviceKind.ROUTER, "Box ou routeur")
            "printer" in type -> DeviceHint(DeviceKind.PRINTER, "Imprimante")
            "digitalsecuritycamera" in type -> DeviceHint(DeviceKind.CAMERA, "Caméra")
            "sonos" in maker -> DeviceHint(DeviceKind.SPEAKER, "Enceinte Sonos")
            NAS_BRANDS.any { it in maker } -> DeviceHint(DeviceKind.NAS, "NAS")
            "hue" in maker && "philips" in maker -> DeviceHint(DeviceKind.SMART_HOME, "Pont Philips Hue")
            listOf("playstation", "xbox", "nintendo").any { it in maker } -> DeviceHint(DeviceKind.TV, "Console de jeux")
            else -> null
        }
    }
    return when {
        "mediarenderer" in type || upnp.services.any { it.equals("dial", ignoreCase = true) } ->
            DeviceHint(DeviceKind.TV, "Téléviseur ou lecteur multimédia")
        "mediaserver" in type -> DeviceHint(DeviceKind.SERVER, "Serveur multimédia")
        else -> null
    }
}

/**
 * Système d'exploitation probable : bannière SSH, serveur web, modèle Apple, en-tête
 * UPnP, ports caractéristiques, NetBIOS, à défaut le TTL des réponses au ping.
 */
fun guessOs(host: Host): OsGuess? {
    val ssh = host.openPorts.firstOrNull { it.port == 22 || it.port == 2222 }?.banner
    ssh?.let(::osFromSoftware)?.let { return OsGuess(it, "bannière SSH") }
    host.web.mapNotNull { it.server }.firstNotNullOfOrNull(::osFromSoftware)?.let { return OsGuess(it, "serveur web") }
    host.openPorts.mapNotNull { it.banner }.firstNotNullOfOrNull(::osFromSoftware)?.let { return OsGuess(it, "bannière") }
    host.mdns?.appleModel?.let(::appleOs)?.let { return OsGuess(it, "Bonjour") }
    host.upnp?.server?.let(::osFromUpnpServer)?.let { return OsGuess(it, "UPnP") }
    val ports = host.ports
    when {
        62078 in ports -> return OsGuess("iOS ou iPadOS", "ports")
        135 in ports || 3389 in ports -> return OsGuess("Windows", "ports")
        5555 in ports -> return OsGuess("Android", "ports")
    }
    if (host.netbios?.mac != null) return OsGuess("Windows", "NetBIOS")
    val types = host.mdns?.types.orEmpty()
    if ("_companion-link._tcp" in types || "_rdlink._tcp" in types) return OsGuess("iOS ou macOS", "Bonjour")
    val ttl = host.ttl ?: return null
    return OsGuess(osFromTtl(initialTtl(ttl), classify(host)?.kind), "TTL $ttl")
}

/**
 * Système d'après la valeur de départ du TTL, nuancé par le type d'appareil : les
 * objets connectés (ESP8266 : 128) ne sont pas des PC Windows.
 */
internal fun osFromTtl(initial: Int, kind: DeviceKind?): String = when (kind) {
    DeviceKind.IOT -> "Système embarqué"
    DeviceKind.PHONE -> if (initial == 64) "Android ou iOS" else "Système mobile"
    DeviceKind.CAMERA, DeviceKind.PRINTER, DeviceKind.ROUTER, DeviceKind.SPEAKER, DeviceKind.TV, DeviceKind.NAS,
    DeviceKind.SERVER, DeviceKind.SMART_HOME,
    -> if (initial == 64) "Linux" else "Système embarqué"
    DeviceKind.COMPUTER -> when (initial) {
        128 -> "Windows"
        64 -> "Linux ou macOS"
        else -> "Système inconnu"
    }
    DeviceKind.OTHER, null -> when (initial) {
        128 -> "Windows"
        64 -> "Linux, Android, macOS ou iOS"
        255 -> "Système embarqué ou équipement réseau"
        else -> "Système embarqué"
    }
}

/** Système désigné par un logiciel (« OpenSSH_9.2p1 Debian-2 », « Apache/2.4.57 (Ubuntu) »). */
internal fun osFromSoftware(software: String): String? {
    val s = software.lowercase()
    return when {
        "ubuntu" in s -> "Linux (Ubuntu)"
        "raspbian" in s -> "Linux (Raspberry Pi OS)"
        "debian" in s || "deb1" in s -> "Linux (Debian)"
        "fedora" in s -> "Linux (Fedora)"
        "centos" in s -> "Linux (CentOS)"
        "red hat" in s || "rhel" in s -> "Linux (Red Hat)"
        "freebsd" in s -> "FreeBSD"
        "openbsd" in s -> "OpenBSD"
        "for_windows" in s || "microsoft" in s || "(win64)" in s || "(win32)" in s -> "Windows"
        "dropbear" in s -> "Linux embarqué"
        "rosssh" in s || "mikrotik" in s -> "MikroTik RouterOS"
        "cisco" in s -> "Cisco IOS"
        else -> null
    }
}

/** Système annoncé dans l'en-tête `SERVER` d'une réponse UPnP (« Linux/4.9 UPnP/1.0 … »). */
internal fun osFromUpnpServer(server: String): String? {
    val s = server.lowercase()
    return when {
        "windows" in s -> "Windows"
        "darwin" in s || "mac os" in s -> "macOS"
        "android" in s -> "Android"
        "freebsd" in s -> "FreeBSD"
        "linux" in s -> "Linux"
        else -> null
    }
}

/** Système d'un appareil Apple d'après son identifiant de modèle. */
private fun appleOs(model: String): String? = when (appleModelName(model)) {
    null -> null
    "iPhone", "iPod touch" -> "iOS"
    "iPad" -> "iPadOS"
    "Apple TV" -> "tvOS"
    "HomePod" -> "audioOS"
    "Apple Watch" -> "watchOS"
    "Apple Vision Pro" -> "visionOS"
    else -> "macOS"
}
