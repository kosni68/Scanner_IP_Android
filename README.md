# Scanner IP 

Application Android qui liste les appareils de votre réseau local et vous dit, pour
chaque adresse IP, à quel appareil elle correspond : nom donné par la box, modèle,
page web, services ouverts.

## Fonctionnalités

- **Réseau proposé automatiquement** : l'application lit l'adresse du téléphone, la
  passerelle (la box) et les serveurs DNS du Wi-Fi, et propose le réseau à scanner
  (`192.168.1.0/24` par exemple).
- **Cibles libres** : une adresse (`192.168.1.20`), un réseau (`192.168.1.0/24`,
  jusqu'à `/22`, soit 1 024 adresses) ou une plage (`192.168.1.10-50` ou
  `192.168.1.10-192.168.1.50`). Seules les adresses privées sont acceptées
  (10.x.x.x, 172.16 à 172.31.x.x, 192.168.x.x).
- **Détection** : ping de toutes les adresses, puis 25 ports TCP courants (HTTP, SSH,
  DNS, MQTT, RTSP, SMB, impression, Google Cast, AirPlay, Home Assistant…). Un
  appareil qui ignore le ping mais répond sur un port (même pour refuser la
  connexion) est trouvé quand même.
- **Identification** de chaque appareil trouvé :
  - nom attribué par la box (requête DNS inverse envoyée directement à la box) ;
  - titre de sa page web et logiciel du serveur web ;
  - type probable d'après les ports et la page (box, caméra, imprimante, NAS,
    Home Assistant, broker MQTT, ESPHome, Tuya, Sonos…) ;
  - modules **Shelly** (toutes générations) : nom donné dans l'application Shelly,
    modèle, adresse MAC, préfixe MQTT, nom des relais ou volets.
- **Résultats** au fil du scan, triés par adresse, avec badges « Ce téléphone » et
  « Passerelle », filtre (nom, adresse, modèle, MAC, port…), bouton pour ouvrir
  l'interface web de l'appareil et pour copier son adresse.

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
| Internet | Ping, connexions TCP, pages web et DNS vers les appareils du réseau local. |
| État du réseau | Adresse du téléphone, passerelle et DNS du Wi-Fi. |
| Appareils du réseau local (Android 17 et suivants) | Exigée par Android pour joindre les appareils locaux ; demandée au premier scan. |

L'application ne contacte que des adresses privées du réseau local. Elle n'envoie
rien sur Internet, ne conserve aucun résultat et ne contient ni publicité ni
traqueur.

## Limites

- **Adresses MAC** : depuis Android 10, les applications n'ont plus accès à la table
  ARP ; l'adresse MAC n'est affichée que si l'appareil l'annonce lui-même (modules
  Shelly).
- Un appareil qui ignore le ping et tous les ports sondés (téléphone en veille,
  pare-feu strict) reste invisible.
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
```

## Organisation

| Dossier | Contenu |
| --- | --- |
| `core/` | Moteur : cibles, ping, sondes TCP non bloquantes, DNS inverse, pages web, identité Shelly, scanner. |
| `app/` | Application Android (Jetpack Compose, Material 3). |
| `.github/workflows/` | CI (tests, lint, APK) et publication des versions. |

## Publier une version

1. Mettre à jour `versionCode` et `versionName` dans `app/build.gradle.kts`.
2. Pousser une étiquette `vX.Y.Z` égale à `versionName` : le workflow **Publication**
   compile, signe l'APK et crée la version dans les Releases.

La signature utilise les secrets du dépôt `SIGNING_KEYSTORE_BASE64`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` et `SIGNING_KEY_PASSWORD`.
