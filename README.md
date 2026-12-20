# TP 4 · Réservation d'hôtels par services gRPC

MAHDI Abderaouf, SAHNOUNE Rayane · HAI704I, Université de Montpellier, 2026-2027

Ce document dit **comment** construire, lancer et utiliser l'application. Le compte-rendu dit **pourquoi**.

## 1. Le projet

Quatre modules Maven. Les trois applications tournent dans des **processus séparés** et ne partagent que les contrats :

- `contrats/` : les deux fichiers `.proto` et le code que Maven en engendre. Aucun code serveur.
- `hotel/` : **serveur gRPC**. Offres, photos, réservations. Authentifie les agences, applique le tarif de chacune,
  enregistre les réservations en JPA/H2. Un processus et un port **par hôtel**, tous lancés depuis le même jar.
- `agence/` : **client gRPC** des hôtels et **serveur gRPC** pour le comparateur. Envoie les offres en flux, au fur et
  à mesure que les hôtels répondent. Un processus et un port par agence, même jar.
- `comparateur/` : **client gRPC** des agences, sans serveur. Classe les offres par prix et réserve. S'utilise par une
  interface en ligne de commande (CLI).

```text
                      flux serveur                          appels unaires
+---------------+                  +------------------+  agence-id / secret   +-------------------------+
|  Comparateur  | ===============> |  agence1   :9191 | --------------------> |  Hôtel Peyrou     :9091 |
|  (CLI,        |                  |  tarif 90 %      | --------------------> |  Hôtel Antigone   :9092 |
|   sans port)  | ===============> |  agence2   :9192 | - - - - - - - - - - > |  Hôtel Comédie    :9093 |
|               |                  |  tarif 95 %      |                       |  (configuré, éteint)    |
+---------------+                  +------------------+                       +-------------------------+
                                   chaque agence interroge les trois hôtels
```

Règles métier principales :

- le prix dépend de l'agence : l'hôtel applique un pourcentage de son prix de base, qui ne sort jamais de l'hôtel ;
- une agence inconnue ou au secret faux reçoit `UNAUTHENTICATED` ; une agence sans droit de réserver,
  `PERMISSION_DENIED` ;
- une réservation porte une **clé d'idempotence** : rejouée avec la même clé, elle rend la même référence
  (`deja_traitee = true`) sans rien créer ;
- un hôtel éteint ou lent est **nommé** avec la cause, et les offres des autres sont rendues.

## 2. Environnement

| Élément | Version |
|---------|---------|
| JDK     | OpenJDK 25.0.5, code compilé pour Java 17 (`maven.compiler.release`). Java 17 au minimum. |
| Maven   | Apache Maven 3.10.0 par le wrapper `./mvnw` fourni (rien à installer). Un Maven installé doit être en 3.9.6 ou plus. |
| Système | Ubuntu 26.04.1 LTS |
| IDE     | IntelliJ IDEA 2026.2.3, avec Maven en ligne de commande |
| Outils  | Postman (appels gRPC) ; `openssl` pour le bonus D seulement |

Le réseau n'est nécessaire qu'à la première construction (Maven, dépendances, `protoc` et le greffon gRPC).
L'exécution n'utilise que `localhost`.

## 3. Structure des sources

### L'archive rendue

```text
MAHDI_SAHNOUNE_HAI704I_TP4/
|-- Compte-Rendu.pdf
|-- README.pdf           ce document
|-- liens.txt            dépôt Git et vidéo
|-- releves/             relevés Postman et console, par étape
|-- video/               demonstration.mp4
`-- source/              le projet Maven, décrit ci-dessous
```

Dans le dépôt Git, `releves/` est à la racine du projet.

### Le projet

```text
source/
|-- pom.xml  mvnw                      projet parent : versions communes et liste des modules
|-- README.md                          ce document, en Markdown
|-- docs/A1-contrat.md                 le contrat de l'étape A1 et ses tableaux
|-- donnees-hotels/                    données d'exemple : peyrou.csv, antigone.csv, photos/
|-- scripts/gen-cert.sh                certificat de démonstration (bonus D)
|-- contrats/src/main/proto/
|   |-- hotel/v1/hotel.proto           contrat hôtel <-> agence
|   `-- agence/v1/agence.proto         contrat agence <-> comparateur
|-- hotel/src/main/
|   |-- resources/                     application.properties, et un profil par hôtel (peyrou, antigone, tls)
|   `-- java/.../hotel/
|       |-- ServiceHotelImpl           le service gRPC
|       |-- IdentiteAgence, Partenaires        identité des agences, tarifs et droits
|       |-- Correlation, Latence               journal des appels ; simulation d'un hôtel lent
|       |-- ErreursImprevues                   toute exception imprévue devient UNAVAILABLE ou INTERNAL
|       |-- Catalogue, Chambre, HotelConfig    offres lues dans le CSV
|       `-- Reservations, ReservationsJpa, ReservationEntite, ReservationEntiteDepot     persistance
|-- agence/src/main/
|   |-- resources/                     application.properties (agence1), application-agence2.properties
|   `-- java/.../agence/
|       |-- metier/                    Agence, Hotel (interface), Offre, Echec... aucun import gRPC
|       `-- grpc/                      HotelGrpc (client des hôtels), ServiceAgenceImpl (serveur), Correlation
`-- comparateur/src/main/
    |-- resources/application.properties       agences interrogées
    `-- java/.../comparateur/
        |-- cli/                       Console
        |-- metier/                    Comparateur, Agence (interface), Resultat, exceptions... aucun import gRPC
        `-- grpc/                      AgenceGrpc
```

Les tests sont dans `src/test/java/` de chaque module : 34 en tout (hôtel 17, agence 7, comparateur 10). Ils utilisent
des canaux gRPC en mémoire, sans réseau ni base.

### Ce qui est engendré

À chaque construction, Maven engendre les messages et les stubs depuis les `.proto`, dans
`contrats/target/generated-sources/protobuf/`. Ces classes (paquets `fr.umontpellier.hai704i.contrats.*`) ne sont
**jamais modifiées ni versionnées**. Tout le reste est écrit par nous.

### Organisation du client (comparateur)

```text
cli / Console             menu, saisie, affichage ; ne connaît ni message ni statut gRPC
   |
metier / Comparateur      interroge les agences en parallèle, classe, réserve (un réessai avec la même clé)
   |
metier / Agence           interface : ce que le métier attend d'une agence
   |
grpc / AgenceGrpc         seul endroit qui parle gRPC : canal, deadline, messages, statuts -> exceptions du métier
   v
agences
```

L'agence suit le même découpage vers les hôtels (`Agence`, interface `Hotel`, `HotelGrpc`).

## 4. Dépendances

| Module              | Dépendance                                          | Version       | Usage                              |
|---------------------|-----------------------------------------------------|---------------|------------------------------------|
| contrats            | `grpc-protobuf`, `grpc-stub`                        | 1.84.1        | messages et stubs                  |
| contrats            | `protobuf-java`                                     | 4.36.2        | Protocol Buffers                   |
| contrats            | `io.github.ascopes:protobuf-maven-plugin`           | 5.1.12        | génération du code                 |
| hotel, agence       | `spring-boot-starter-grpc-server`                   | 4.1.3         | serveur gRPC, réflexion            |
| agence, comparateur | `spring-boot-starter-grpc-client`                   | 4.1.3         | client gRPC                        |
| hotel               | `spring-boot-starter-data-jpa`, `h2`                | (Spring Boot) | réservations en base H2            |
| les trois           | `junit-jupiter`, `grpc-inprocess`                   | (Spring Boot, gRPC) | tests                        |

## 5. Construction

Depuis la racine du projet (`source/` dans l'archive) :

```bash
./mvnw clean package
```

Cette commande construit les modules dans l'ordre (`contrats`, `hotel`, `agence`, `comparateur`), exécute les tests et
produit `hotel/target/hotel-1.0.0.jar`, `agence/target/agence-1.0.0.jar` et
`comparateur/target/comparateur-1.0.0.jar`.

| Besoin                         | Commande                            |
|--------------------------------|-------------------------------------|
| Construire sans les tests      | `./mvnw clean package -DskipTests`  |
| Tester un seul module          | `./mvnw -pl hotel -am test`         |

Si `./mvnw` n'est pas exécutable après l'extraction : `chmod +x mvnw scripts/gen-cert.sh`.

## 6. Lancement

Toutes les commandes se lancent **depuis la racine du projet** : les chemins des données sont relatifs.
**Les hôtels d'abord, puis les agences, puis le comparateur**, chacun dans son terminal. Attendre
`Started Application` avant de passer au suivant.

**1. Deux hôtels**

```bash
java -jar hotel/target/hotel-1.0.0.jar --spring.profiles.active=peyrou
```
```bash
java -jar hotel/target/hotel-1.0.0.jar --spring.profiles.active=antigone
```

**2. Deux agences**

```bash
java -jar agence/target/agence-1.0.0.jar
```
```bash
java -jar agence/target/agence-1.0.0.jar --spring.profiles.active=agence2
```

**3. Le comparateur**

```bash
java -jar comparateur/target/comparateur-1.0.0.jar
```

L'hôtel Comédie figure dans la configuration des agences mais n'est pas lancé : chaque recherche montre donc un hôtel
injoignable. C'est voulu.

**Arrêt** : `0` ou Ctrl+D au menu du comparateur, Ctrl+C pour une agence ou un hôtel. Les réservations restent en base.

Avec un JDK 24 ou plus, Java affiche au démarrage un avertissement « restricted method » dû à Netty, sans conséquence.
Pour le masquer : `java --enable-native-access=ALL-UNNAMED -jar ...`.

Depuis un IDE : importer le `pom.xml` racine comme projet Maven, puis créer une configuration par processus sur la
classe `Application` du module, avec les mêmes options et la **racine du projet** comme dossier de travail.

### Ports

| Processus       | Port | Profil ou option                    | Base                       |
|-----------------|------|-------------------------------------|----------------------------|
| Hôtel Peyrou    | 9091 | `peyrou`                            | `donnees/peyrou.mv.db`     |
| Hôtel Antigone  | 9092 | `antigone`                          | `donnees/antigone.mv.db`   |
| Hôtel Comédie   | 9093 | voir « un troisième hôtel »         | `donnees/comedie.mv.db`    |
| agence1         | 9191 | (défaut)                            | aucune                     |
| agence2         | 9192 | `agence2`                           | aucune                     |
| Comparateur     | -    | aucun port                          | aucune                     |

Pour changer un port : `--spring.grpc.server.port=<port>`.

### Simuler une panne

| Situation               | Comment                                                               | Ce qu'affiche le comparateur              |
|-------------------------|-----------------------------------------------------------------------|-------------------------------------------|
| Hôtel lent, mais à temps | lancer l'hôtel avec `--hotel.latence=1500ms`                         | ses offres arrivent après les autres      |
| Hôtel trop lent         | lancer l'hôtel avec `--hotel.latence=5s` (l'agence abandonne à 2 s)   | `PANNE Hotel ... n'a pas répondu à temps` |
| Hôtel ou agence arrêté  | Ctrl+C dans son terminal                                              | `PANNE ... injoignable ou indisponible`   |
| Secret erroné           | lancer l'agence avec `--agence.secret=faux`                           | `REFUS Hotel ... refuse notre agence`     |

### Un troisième hôtel

Comédie est déjà connu des agences, il suffit de le lancer. Sans `--hotel.offres`, il utilise `peyrou.csv` :

```bash
java -jar hotel/target/hotel-1.0.0.jar --spring.grpc.server.port=9093 \
  --hotel.nom="Hotel Comedie" --hotel.base=comedie
```

Tout autre hôtel doit être ajouté à la configuration des agences (section 7).

### Une troisième agence

1. Chaque hôtel doit la connaître. Ajouter à son lancement :

   ```text
   --hotel.agences.agence3.secret=secret-agence-3 --hotel.agences.agence3.tarif-pourcent=80 --hotel.agences.agence3.peut-reserver=true
   ```

2. Lancer l'agence :

   ```bash
   java -jar agence/target/agence-1.0.0.jar --spring.grpc.server.port=9193 \
     --agence.id=agence3 --agence.secret=secret-agence-3
   ```

3. L'ajouter à la configuration du comparateur (section 7).

## 7. Configuration

Aucun de ces changements ne demande de recompiler.

### Hôtels interrogés par une agence

Dans `agence/src/main/resources/application.properties`, une entrée par hôtel :

```properties
agence.hotels[0].id=peyrou
agence.hotels[0].nom=Hotel Peyrou
agence.hotels[0].hote=localhost
agence.hotels[0].port=9091
```

L'`id` préfixe les offres de cet hôtel (`peyrou:1`), car deux hôtels peuvent employer les mêmes identifiants.

### Agences interrogées par le comparateur

Dans `comparateur/src/main/resources/application.properties` :

```properties
comparateur.agences[0].nom=agence1
comparateur.agences[0].hote=localhost
comparateur.agences[0].port=9191
```

### Modifier une liste sans recompiler

Écrire la liste dans un fichier, par exemple `mes-agences.properties`, et le donner au lancement :

```bash
java -jar comparateur/target/comparateur-1.0.0.jar \
  --spring.config.additional-location=file:mes-agences.properties
```

Le fichier doit contenir **toute** la liste : elle remplace celle du jar, elle ne la complète pas. Même principe pour
`agence.hotels` avec le jar de l'agence.

### Agences partenaires, secrets et tarifs

Dans `hotel/src/main/resources/application.properties` :

| Agence     | Secret (démonstration) | Variable d'environnement | Tarif | Réserver |
|------------|------------------------|--------------------------|-------|----------|
| `agence1`  | `secret-agence-1`      | `SECRET_AGENCE1`         | 90 %  | oui      |
| `agence2`  | `secret-agence-2`      | `SECRET_AGENCE2`         | 95 %  | oui      |
| `lecture`  | `secret-lecture`       | `SECRET_LECTURE`         | 100 % | non      |
| `hotelier` | `secret-hotelier`      | `SECRET_HOTELIER`        | 100 % | non ; déclare les fermetures (bonus B) |

```properties
hotel.agences.agence1.secret=${SECRET_AGENCE1:secret-agence-1}
hotel.agences.agence1.tarif-pourcent=90
hotel.agences.agence1.peut-reserver=true
```

Ce sont des **secrets de démonstration**. Pour en utiliser d'autres, définir la variable d'environnement dans le
terminal de chaque hôtel **et** dans celui de l'agence concernée.

### Délais

| Propriété           | Défaut | Rôle                                         |
|---------------------|--------|----------------------------------------------|
| `agence.delai`      | 2 s    | deadline de chaque appel agence -> hôtel      |
| `comparateur.delai` | 8 s    | deadline de chaque appel comparateur -> agence |

### Base de données

Base H2 en fichier, une par hôtel : `jdbc:h2:file:./donnees/<hotel.base>` (`donnees/peyrou.mv.db`,
`donnees/antigone.mv.db`). Le dossier est créé au premier lancement. Les réservations et leurs clés de rejeu survivent
à l'arrêt de l'hôtel.

**Repartir d'une base vide** : arrêter les hôtels, puis `rm -r donnees`.

## 8. Jeu de données

Les offres sont lues au démarrage dans `donnees-hotels/*.csv`. Prix par nuit :

| Offre        | Chambre   | Lits | Prix de base | agence1 | agence2 | Photo |
|--------------|-----------|------|--------------|---------|---------|-------|
| `peyrou:1`   | double    | 2    | 89,00 €      | 80,10 € | 84,55 € | oui   |
| `peyrou:2`   | familiale | 4    | 145,00 €     | 130,50 €| 137,75 €| oui   |
| `peyrou:3`   | simple    | 1    | 55,00 €      | 49,50 € | 52,25 € | oui   |
| `peyrou:4`   | suite     | 3    | 210,00 €     | 189,00 €| 199,50 €| non   |
| `antigone:1` | double    | 2    | 99,00 €      | 89,10 € | 94,05 € | oui   |
| `antigone:2` | simple    | 1    | 60,00 €      | 54,00 € | 57,00 € | oui   |
| `antigone:3` | familiale | 4    | 160,00 €     | 144,00 €| 152,00 €| oui   |

Toutes les dates sont possibles. Une chambre n'est proposée que si elle a assez de lits et si elle est libre pour
toutes les nuits demandées.

## 9. Utilisation de la CLI

```text
1. Chercher des offres
2. Consulter une offre
3. Enregistrer la photo d'une offre
4. Réserver une offre
0. Quitter
Choix :
```

- `1` : arrivée et départ (`AAAA-MM-JJ`), nombre de personnes. Les offres s'affichent au fil des réponses, avec le temps
  écoulé, puis le classement par prix.
- `2`, `3`, `4` : demandent le **numéro de l'offre dans le dernier classement**. Il faut donc chercher d'abord.
- `3` : enregistre l'image dans le dossier courant (`photo-peyrou-1.jpg`) et affiche son chemin.
- `4` : demande le nom et le prénom, puis affiche la **référence** de la réservation.

Une saisie invalide ou un refus affiche `Impossible : <raison>` et revient au menu. Si l'agence ne répond pas pendant une
réservation, le comparateur réessaie une fois avec la même clé.

Exemple (2027-07-10 au 2027-07-12, 2 personnes, Antigone avec `--hotel.latence=1500ms`) :

```text
Au fil des réponses :
  [  304 ms] PANNE Hotel Comedie (via agence1) : injoignable ou indisponible (UNAVAILABLE : io exception)
  [  747 ms] agence2  peyrou:1     Chambre double       169,10 €
  [  748 ms] agence1  peyrou:1     Chambre double       160,20 €
  ...
  [ 2127 ms] agence1  antigone:1   Chambre double       178,20 €

Classement par prix :
   1. 160,20 €    agence1  Hotel Peyrou     Chambre double       2 lit(s), photo
   2. 169,10 €    agence2  Hotel Peyrou     Chambre double       2 lit(s), photo
   3. 178,20 €    agence1  Hotel Antigone   Chambre double       2 lit(s), photo
  ...
Sans réponse : 2 (voir ci-dessus)
...
Réservation confirmée : R-B18678E4, Hotel Peyrou, 160,20 €
```

Le journal du comparateur est dans `journaux/comparateur.log`, pour ne pas se mêler au menu.

## 10. Appeler les services dans Postman

1. Créer une requête **gRPC** (pas HTTP) vers `localhost:9091` (hôtel) ou `localhost:9191` (agence), **sans TLS**.
2. Choisir la méthode : Postman obtient la liste par **réflexion**. Sinon, importer le `.proto` depuis
   `contrats/src/main/proto/`, en donnant ce dossier comme chemin d'import (`agence.proto` importe `hotel.proto`).
3. Pour un **hôtel**, ajouter dans l'onglet Metadata `agence-id` = `agence1` et `agence-secret` = `secret-agence-1`.
   Une **agence** ne demande aucune métadonnée.

| Service                          | Méthode              | Mode         |
|----------------------------------|----------------------|--------------|
| `hai704i.hotel.v1.ServiceHotel`  | `RechercherOffres`, `ConsulterOffre`, `ObtenirPhoto`, `Reserver` | unaire |
| `hai704i.hotel.v1.ServiceHotel`  | `DeclarerFermetures` (bonus B) | flux client  |
| `hai704i.agence.v1.ServiceAgence`| `RechercherOffres`   | flux serveur |
| `hai704i.agence.v1.ServiceAgence`| `ConsulterOffre`, `ObtenirPhoto`, `Reserver` | unaire |

`RechercherOffres`, hôtel ou agence :

```json
{"sejour": {"arrivee": {"annee": 2027, "mois": 5, "jour": 10},
            "depart":  {"annee": 2027, "mois": 5, "jour": 12}, "nb_personnes": 2}}
```

`Reserver` auprès d'une agence. Auprès d'un hôtel, `offre_id` est `"1"` au lieu de `"peyrou:1"` :

```json
{"cle_idempotence": "demo-1", "offre_id": "peyrou:1",
 "sejour": {"arrivee": {"annee": 2027, "mois": 5, "jour": 10},
            "depart":  {"annee": 2027, "mois": 5, "jour": 12}, "nb_personnes": 2},
 "client": {"nom": "Lovelace", "prenom": "Ada"}}
```

**Rejeu** : envoyer deux fois ce même message. La référence est identique et `deja_traitee` passe à `true`.

## 11. Parties bonus

| Bonus | Réalisé | Comment le voir |
|-------|---------|-----------------|
| B, second mode de flux | oui | ci-dessous |
| C, intercepteurs       | oui | ci-dessous |
| D, TLS                 | oui | ci-dessous |
| E, interface graphique | non | |

**B : l'hôtelier déclare ses fermetures (flux client).** Dans Postman, sur l'hôtel, méthode `DeclarerFermetures`,
métadonnées `agence-id` = `hotelier` et `agence-secret` = `secret-hotelier`. Envoyer un ou plusieurs messages, puis
**End Streaming** : la réponse donne le nombre de fermetures reçues. Les chambres disparaissent alors des recherches.
Les fermetures sont en mémoire, donc perdues au redémarrage de l'hôtel.

```json
{"offre_id": "1", "debut": {"annee": 2027, "mois": 3, "jour": 27}, "fin": {"annee": 2027, "mois": 3, "jour": 30}}
```

**C : corrélation et deadline.** Faire une recherche dans la CLI, puis retrouver le même identifiant entre crochets dans
`journaux/comparateur.log` et dans les consoles de l'agence et de l'hôtel, avec la deadline restante. Pour voir la
deadline du comparateur borner les appels de l'agence, lancer le comparateur avec `--comparateur.delai=1s` et un hôtel
avec `--hotel.latence=5s`.

**D : TLS entre l'agence et l'hôtel Peyrou.**

```bash
./scripts/gen-cert.sh        # écrit certs/hotel-cert.pem et certs/hotel-key.pem, valables 30 jours
java -jar hotel/target/hotel-1.0.0.jar --spring.profiles.active=peyrou,tls
java -jar agence/target/agence-1.0.0.jar --CERT_PEYROU=certs/hotel-cert.pem
```

Sans `--CERT_PEYROU`, l'agence appelle en clair et Peyrou devient injoignable pour elle. Dans Postman, activer TLS et
ajouter `certs/hotel-cert.pem` aux certificats d'autorité (Settings > Certificates). La clé privée n'est pas fournie :
chacun génère la sienne.

## 12. Liens

- Dépôt Git : <https://github.com/Raouf404/TP4_gRPC>
- Vidéo de démonstration : <https://drive.google.com/file/d/194aumasE5cusnS6Kgv5B9yvdSsHvOr0s/view?usp=sharing>
