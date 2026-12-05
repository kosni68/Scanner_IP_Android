package io.github.kosni68.scannerip.core

/** Façon dont un appareil a été trouvé. */
enum class Discovery(val label: String) {
    PING("ping"),
    TCP("ports TCP"),
    MDNS("Bonjour (mDNS)"),
    SSDP("UPnP (SSDP)"),
}

/** Appareil actif trouvé par un scan, et tout ce qu'il a révélé de lui-même. */
data class Host(
    val ip: Ipv4,
    /**
     * Temps de réponse au ping, à défaut de la réponse TCP la plus rapide (ms) ; `null`
     * pour un appareil qui n'a répondu qu'aux annonces en multidiffusion.
     */
    val latencyMs: Double? = null,
    val openPorts: List<OpenPort> = emptyList(),
    /** Nom DNS, souvent fourni par la box. */
    val hostname: String? = null,
    /** Pages d'accueil lues (une par port web, trois au plus). */
    val web: List<WebInfo> = emptyList(),
    /** Identité annoncée par l'appareil lui-même (modules Shelly). */
    val identity: Identity = Identity(),
    /** Nom `.local` et services annoncés en mDNS (Bonjour). */
    val mdns: MdnsInfo? = null,
    /** Nom, groupe de travail et adresse MAC NetBIOS (Windows, Samba). */
    val netbios: NetbiosInfo? = null,
    /** Fiche UPnP : nom, fabricant, modèle, numéro de série. */
    val upnp: UpnpInfo? = null,
    /** TTL de la réponse au ping du système. */
    val ttl: Int? = null,
    val foundBy: Set<Discovery> = emptySet(),
) {
    val ports: List<Int> get() = openPorts.map { it.port }

    /** Titre de la première page web qui en a un. */
    val httpTitle: String? get() = web.firstNotNullOfOrNull { it.title }

    /** Logiciel du premier serveur web qui l'annonce. */
    val httpServer: String? get() = web.firstNotNullOfOrNull { it.server }

    /**
     * Nom affiché : celui donné à l'appareil (Shelly, Bonjour, UPnP), à défaut son nom
     * DNS, NetBIOS ou `.local`, ou le titre de sa page web.
     */
    val displayName: String?
        get() = identity.deviceName ?: mdns?.friendlyName ?: upnp?.friendlyName ?: hostname ?: netbios?.name
            ?: mdns?.hostname ?: httpTitle

    /** Modèle annoncé (Shelly, Bonjour, UPnP). */
    val model: String?
        get() = identity.model ?: mdns?.model ?: upnp?.let { upnp ->
            val model = upnp.model ?: return@let null
            // Marque citée une fois : « UGREEN DXP2800 », pas « Ugreen Group Limited UGREEN DXP2800 ».
            val brand = upnp.manufacturer?.substringBefore(' ')
            val maker = upnp.manufacturer?.takeIf { brand != null && !model.contains(brand, ignoreCase = true) && it.length <= 24 }
            listOfNotNull(maker, model).joinToString(" ")
        }

    /** Fabricant annoncé (UPnP, Bonjour). */
    val manufacturer: String? get() = upnp?.manufacturer ?: mdns?.manufacturer

    /** Adresse MAC annoncée par l'appareil (Shelly, NetBIOS, Bonjour). */
    val mac: String? get() = identity.mac ?: netbios?.mac ?: mdns?.mac

    /** Type d'appareil probable. */
    val hint: DeviceHint? get() = classify(this)

    /** Système d'exploitation probable. */
    val os: OsGuess? get() = guessOs(this)

    /** Interface web à ouvrir dans le navigateur. */
    val webUrl: String? get() = upnp?.presentationUrl?.takeIf { webUrl(ip, ports) == null } ?: webUrl(ip, ports)

    /**
     * Détails sous le nom : modèle, nom DNS, adresse MAC, préfixe MQTT ; la page web
     * n'est citée que si l'appareil n'a pas annoncé son modèle.
     */
    fun details(): String {
        val name = displayName
        val model = model
        return listOfNotNull(
            model,
            hostname?.takeIf { it != name },
            mac?.let { "MAC $it" },
            identity.mqttPrefix?.let { "MQTT : $it" },
            httpTitle?.takeIf { model == null && it != name },
            httpServer?.takeIf { model == null }?.let { "Serveur web : $it" },
        ).joinToString(" · ")
    }

    /** L'appareil correspond-il au filtre (adresse, nom, modèle, MAC, service, système…) ? */
    fun matches(filter: String): Boolean {
        val needle = filter.trim().lowercase()
        if (needle.isEmpty()) return true
        val fields = listOf(
            ip.toString(), hostname, hint?.label, os?.name, model, manufacturer, mac,
            identity.deviceName, identity.deviceId, identity.mqttPrefix,
            mdns?.hostname, mdns?.friendlyName, netbios?.name, netbios?.workgroup,
            upnp?.friendlyName, upnp?.modelDescription, upnp?.serialNumber,
        ) + web.flatMap { listOf(it.title, it.server, it.poweredBy, it.authRealm, it.tls?.subject) } +
            openPorts.flatMap { listOf("${it.service} ${it.port}", it.banner) } +
            mdns?.services.orEmpty().flatMap { listOf(it.label, it.instance) }
        return fields.any { it?.lowercase()?.contains(needle) == true }
    }
}

/** Adresse MAC aléatoire (bit « administrée localement ») : téléphones et ordinateurs récents en Wi-Fi. */
fun isRandomMac(mac: String): Boolean = mac.getOrNull(1)?.digitToIntOrNull(16)?.and(0x2) == 0x2
