# Scanner IP 

Application Android qui liste les appareils de votre réseau local et vous dit, pour
chaque adresse IP, à quel appareil elle correspond : nom, type, fabricant, modèle,
système, services ouverts, pages web et tout ce que l'appareil annonce de lui-même.

## Fonctionnalités

- **Réseau proposé automatiquement** : l'application lit l'adresse du téléphone, la
  passerelle (la box) et les serveurs DNS du Wi-Fi, et propose le réseau à scanner
  (`192.168.1.0/24` par exemple).
- **Cibles libres** : une adresse (`192.168.1.20`), un réseau (`192.168.1.0/24`,
  jusqu'à `/22`, soit 1 024 adresses) ou une plage (`192.168.1.10-50` ou
  `192.168.1.10-192.168.1.50`). Seules les adresses privées sont acceptées
  (10.x.x.x, 172.16 à 172.31.x.x, 192.168.x.x).
- **Détection** :
  - ping de toutes les adresses, puis 70 ports TCP (HTTP, SSH, DNS, SMB, RTSP, MQTT,
    impression, Google Cast, AirPlay, Home Assistant, Plex, bases de données,
    enregistreurs vidéo…) sur les appareils qui ont répondu ;
  - les adresses muettes au ping sont sondées sur 25 ports courants, puis sur tous
    s'il y a une réponse (même un refus de connexion) ;
  - recherche **Bonjour (mDNS)** et **UPnP (SSDP)** en multidiffusion, qui trouve
    aussi les appareils qui ignorent ping et ports.
- **Identification** de chaque appareil trouvé :
  - nom attribué par la box (requête DNS inverse envoyée directement à la box) ;
  - **Bonjour** : nom `.local`, services annoncés (AirPlay, Google Cast, impression,
    HomeKit, partage de fichiers…), nom donné à l'appareil, modèle (Apple, Google Cast,
    imprimantes, HomeKit), adresse MAC quand elle est annoncée ;
  - **UPnP** : nom, fabricant, modèle, numéro de série, type d'appareil, interface web,
    système annoncé ;
  - **NetBIOS** : nom de l'ordinateur, groupe de travail et adresse MAC (Windows) ;
  - **pages web** (trois ports au plus) : titre, code de réponse, logiciel du serveur,
    technologie, domaine d'authentification (qui nomme souvent le modèle) et
    **certificat TLS** (titulaire, émetteur, validité, autres noms) ;
  - **bannières** des services qui se présentent (SSH, FTP, SMTP, POP3, IMAP, Telnet,
    MySQL/MariaDB, VNC) et serveur RTSP des caméras ;
  - **système d'exploitation** probable : bannière SSH, serveur web, modèle Apple,
    UPnP, ports caractéristiques, NetBIOS, à défaut le TTL des réponses au ping ;
  - **type** probable (box, PC, Mac, téléphone, imprimante, caméra, TV, enceinte, NAS,
    serveur, domotique, objet connecté…) d'après tous ces indices et le nom de
    l'appareil ;
  - modules **Shelly** (toutes générations) : nom donné dans l'application Shelly,
    modèle, adresse MAC, préfixe MQTT, nom des relais ou volets.
- **Résultats** au fil du scan : carte par appareil (icône du type, nom, adresse,
  modèle, système, temps de réponse en couleur, ports), regroupement par type, tri
  (adresse, nom, temps de réponse, ports), filtre sur tous les champs, badges « Ce
  téléphone » et « Passerelle ».
- **Fiche détaillée** de chaque appareil (identité, réseau, ports et bannières, pages
  web et certificats, Bonjour, UPnP) : un appui copie une valeur ; boutons pour ouvrir
  l'interface web, copier l'adresse ou partager la fiche.
- **Partage** des résultats complets en texte.
- Thème clair et sombre, radar animé pendant le scan.

## Installation

1. Sur le téléphone, ouvrez la page
   [Releases](https://github.com/kosni68/Scanner_IP_Android/releases) et téléchargez le
   fichier `scanner-ip-vX.Y.Z.apk` de la dernière version.
2. Ouvrez-le ; Android demande d'autoriser l'installation depuis le navigateur ou le
   gestionnaire de fichiers.

Android 8.0 ou plus récent. Les versions suivantes s'installent par-dessus la
précédente (même clé de signature).

## Autorisations

| Autorisation | Usage |
| --- | --- |
| Internet | Ping, connexions TCP, pages web, DNS, mDNS, SSDP et NetBIOS vers les appareils du réseau local. |
| État du réseau | Adresse du téléphone, passerelle et DNS du Wi-Fi. |
| Appareils du réseau local (Android 17 et suivants) | Exigée par Android pour joindre les appareils locaux ; demandée au premier scan. |

L'application ne contacte que des adresses privées du réseau local et les adresses de
multidiffusion locales de Bonjour (224.0.0.251) et d'UPnP (239.255.255.250) ; les
fiches UPnP ne sont lues que sur l'appareil qui les annonce. Elle n'envoie rien sur
Internet, ne conserve aucun résultat et ne contient ni publicité ni traqueur. Elle ne
fait que lire ce que les appareils publient : aucune tentative de connexion avec un
identifiant.

## Limites

- **Adresses MAC** : depuis Android 10, les applications n'ont plus accès à la table
  ARP ; l'adresse MAC n'est affichée que si l'appareil l'annonce lui-même (Shelly,
  NetBIOS pour Windows, Bonjour pour ESPHome, AirPlay et Avahi). Celle d'un téléphone
  ou d'un ordinateur récent est souvent aléatoire : la fiche l'indique.
- Le **système d'exploitation** et le **type** sont des déductions : le TTL seul ne
  distingue que des familles (Windows, Linux/Android/Apple, systèmes embarqués).
- Un appareil qui ignore le ping, tous les ports sondés et les recherches Bonjour et
  UPnP (téléphone en veille, pare-feu strict) reste invisible.
- Un **VPN actif** sur le téléphone peut bloquer l'accès au réseau local : le
  désactiver ou y autoriser le réseau local.
- Le nom vient de la box : un appareil qui ne s'annonce pas en DHCP, ou une box
  qui ne publie pas les noms en DNS, laisse le nom vide.

## Compilation

Prérequis : JDK 21 et le SDK Android (le chemin du SDK dans `local.properties` ou la
variable `ANDROID_HOME`).

```sh
./gradlew :core:test          # tests du moteur de scan
./gradlew :app:assembleDebug  # APK : app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:lintDebug
```

Le moteur de scan (`core/`) est un module Kotlin/JVM sans dépendance à Android ; il
se lance aussi depuis un ordinateur :

```sh
./gradlew :core:scan --args="192.168.1.0/24 --dns 192.168.1.254"
./gradlew :core:scan --args="192.168.1.20 --details"   # fiche complète de chaque appareil
```

## Organisation

| Dossier | Contenu |
| --- | --- |
| `core/` | Moteur : cibles, ping, sondes TCP non bloquantes, DNS inverse, mDNS, SSDP/UPnP, NetBIOS, bannières, TTL, pages web et certificats, identité Shelly, classification, scanner. |
| `app/` | Application Android (Jetpack Compose, Material 3). |
| `.github/workflows/` | CI (tests, lint, APK) et publication des versions. |

## Publier une version

1. Mettre à jour `versionCode` et `versionName` dans `app/build.gradle.kts`.
2. Pousser une étiquette `vX.Y.Z` égale à `versionName` : le workflow **Publication**
   compile, signe l'APK et crée la version dans les Releases.

La signature utilise les secrets du dépôt `SIGNING_KEYSTORE_BASE64`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` et `SIGNING_KEY_PASSWORD`.
