# A1 — Le contrat de l'hôtel

> Brouillon à relire et valider à deux avant de coder. Le sujet demande ce contrat « tel que vous l'avez écrit
> avant de coder », suivi de ce que l'implémentation vous a fait changer : notez ici chaque changement ultérieur.

Fichier : `contrats/src/main/proto/hotel/v1/hotel.proto`

## A1.1 — Les choix du `.proto`

### Paquets

| Élément | Valeur | À quoi il sert |
| --- | --- | --- |
| Paquet Protobuf | `hai704i.hotel.v1` | nom sur le fil (`hai704i.hotel.v1.ServiceHotel/Reserver`) ; `v1` permet une future `v2` incompatible à côté |
| Paquet Java | `fr.umontpellier.hai704i.contrats.hotel.v1` | où Maven range les classes engendrées ; ne voyage pas |

### Méthodes

| Méthode | Ce qu'elle fait | Mode | Pourquoi ce mode |
| --- | --- | --- | --- |
| `RechercherOffres` | offres libres pour un séjour, au tarif de l'agence | unaire | un hôtel répond d'un bloc, vite, depuis ses données ; le flux est le rôle de l'agence (A5) |
| `ConsulterOffre` | détail d'une offre, par son identifiant **et le séjour** | unaire | une question, une réponse |
| `ObtenirPhoto` | image d'une chambre | unaire | une image de taille raisonnable tient dans un message |
| `Reserver` | crée une réservation, rejouable | unaire | une demande, une référence |

**Le séjour dans `ConsulterOffre`** : le sujet dit « par son identifiant ». Nous demandons aussi le séjour, parce
que l'offre affiche un prix de séjour (tarif partenaire × nombre de nuits) et une disponibilité, qui n'ont pas de
sens sans dates. Sans séjour, il faudrait rendre un prix par nuit, différent de celui de la recherche ; le client
comparerait deux prix qui ne disent pas la même chose.

**Un message par méthode** : chaque méthode évolue seule. Ajouter un filtre à la recherche ne change pas la
requête de réservation ; et un client lit exactement ce que sa méthode rend, pas un message fourre-tout aux
champs à moitié remplis.

### Types justifiés

| Donnée | Représentation | Pourquoi |
| --- | --- | --- |
| Prix | `Montant { int64 centimes; string devise }` | jamais de `double` : 0,1 + 0,2 ≠ 0,3 en virgule flottante ; les centimes sont exacts |
| Date | `Date { annee; mois; jour }` | une nuit n'a ni heure ni fuseau ; pas de chaîne à analyser. Le type n'interdit pas une date impossible (`Date{2027, 2, 31}` s'écrit) : l'hôtel valide → `INVALID_ARGUMENT` |
| Séjour | `Sejour { arrivee; depart; nb_personnes }` | un seul objet réutilisé par recherche, consultation et réservation |
| Photo | `Photo { bytes contenu; string type_media }` | binaire brut, pas de base64 (+33 % de taille, décodage inutile) ; le type de média dit comment l'ouvrir |
| Photo : où ? | méthode à part `ObtenirPhoto` | la recherche reste légère (TP 3, bonus D : jusqu'à 480× moins d'octets sans l'image) ; et gRPC limite par défaut un message reçu à 4 Mo : une recherche portant plusieurs photos dépasserait vite cette limite, une photo seule par appel reste en dessous |
| Prix maximal | `Montant prix_max` (message) | facultatif : un champ message a une présence explicite, absent ≠ 0 |
| Clé de rejeu | `string cle_idempotence` dans `ReserverRequete` | fait partie de la demande ; traverse les trois niveaux sans dépendre des en-têtes |

**Postman et base64** : `bytes` voyage en binaire ; Postman affiche la réponse en JSON, qui ne sait pas
représenter des octets, d'où le base64 à l'écran seulement.

### Présence explicite

En proto3, un champ simple (nombre, chaîne, booléen) absent est lu comme sa valeur par défaut (0, "", false) :
le destinataire ne distingue pas « absent » de « 0 ». Un champ de type message, lui, sait s'il est présent
(`hasX()`). Le mot-clé `optional` donne cette présence à un champ simple. Observé en A0 : `f_enum` reçu à
`ENUM_0` sans avoir été envoyé, mais `f_sub` (un message) reçu à `null`.

| Champ | Présence nécessaire ? | Pourquoi |
| --- | --- | --- |
| `prix_max` | oui | absent = pas de plafond, à distinguer d'un plafond à 0 : c'est un message, il l'a déjà |
| `sejour`, `arrivee`, `depart`, `client` | oui | messages : absents → `INVALID_ARGUMENT` |
| `nb_personnes` | non | 0 est de toute façon invalide → `INVALID_ARGUMENT` |
| `offre_id`, `cle_idempotence` | non | "" est de toute façon invalide → `INVALID_ARGUMENT` |
| `a_une_photo`, `deja_traitee` | non | `false` est une vraie valeur, pas une absence |

Aucun champ n'a donc besoin de `optional`.

### Ce qui ne circule pas dans les messages

- l'identité et le secret de l'agence (métadonnées, ci-dessous) ;
- le prix de base et les tarifs des autres agences ;
- toute donnée de paiement.

## A1.2 — Ce que le contrat ne dit pas

### Métadonnées

| Clé | Contenu | Pourquoi en métadonnées |
| --- | --- | --- |
| `agence-id` | identifiant de l'agence (`agence1`) | concerne **qui appelle**, pas **ce qui est demandé** : vaut pour toutes les méthodes sans polluer chaque message ; lisible par un intercepteur (bonus C) |
| `agence-secret` | secret partagé, dans la configuration | idem ; jamais dans un message, jamais journalisé |
| `correlation-id` | (bonus C) identifiant de suivi | transversal, propagé du comparateur à l'hôtel |

### Statuts

| Situation | Statut gRPC | Ce que fait le client | Pourquoi pas le voisin |
| --- | --- | --- | --- |
| Recherche sans résultat | `OK`, liste vide | affiche « aucune offre » | ce n'est pas une erreur |
| `agence-id` ou `agence-secret` absent ou faux | `UNAUTHENTICATED` | ne réessaie pas, corrige sa configuration | `PERMISSION_DENIED` supposerait qu'on sait qui appelle |
| Agence connue, autorisée seulement à rechercher (configuration de l'hôtel), qui tente de réserver | `PERMISSION_DENIED` | ne réessaie pas, contacte l'hôtel | l'identité est prouvée, c'est le droit qui manque (≠ `UNAUTHENTICATED`) |
| Dates incohérentes, `nb_personnes` ≤ 0, date impossible, champ obligatoire absent | `INVALID_ARGUMENT` | corrige la demande | faux quel que soit l'état de l'hôtel (≠ `FAILED_PRECONDITION`) |
| Offre inconnue | `NOT_FOUND` | n'insiste pas, relance une recherche | la cible n'existe pas, rien n'entre en conflit |
| `ObtenirPhoto` sur une offre sans photo | `NOT_FOUND` | n'affiche pas d'image (`a_une_photo` évite l'appel) | la ressource demandée, la photo, n'existe pas ; pas `FAILED_PRECONDITION` : aucun changement d'état ne la fera apparaître |
| Chambre déjà prise pour ces nuits | `FAILED_PRECONDITION` | propose une autre offre | la demande est valide mais l'état de l'hôtel s'y oppose ; pas `ALREADY_EXISTS` : la réservation de ce client n'existe pas |
| Même `cle_idempotence`, autre demande | `ALREADY_EXISTS` | génère une nouvelle clé | la clé est déjà prise par une autre réservation |
| Hôtel surchargé, base indisponible | `UNAVAILABLE` | réessaie plus tard (réservation : avec la **même** clé) | panne passagère, la demande n'est pas en cause |
| Délai dépassé (côté client) | `DEADLINE_EXCEEDED` | lecture : réessaie ; réservation : rejoue avec la même clé | le client ignore si l'hôtel a traité la demande |
| Erreur imprévue dans l'hôtel | `INTERNAL` | signale une panne de l'hôtel | jamais `UNKNOWN` : toute exception est traduite |

Les identités, secrets et droits des agences sont dans la configuration de l'hôtel, pas dans le code
(A3.1.3), par exemple :

```properties
hotel.agences.agence1.secret=${SECRET_AGENCE1:secret-agence-1}
hotel.agences.agence1.tarif-pourcent=90
hotel.agences.agence1.peut-reserver=true
hotel.agences.agence2.secret=${SECRET_AGENCE2:secret-agence-2}
hotel.agences.agence2.tarif-pourcent=95
hotel.agences.agence2.peut-reserver=true
hotel.agences.lecture.secret=${SECRET_LECTURE:secret-lecture}
hotel.agences.lecture.tarif-pourcent=100
hotel.agences.lecture.peut-reserver=false
```

### Rejeu d'une réservation

1. Le client tire une `cle_idempotence` (UUID) **une fois** par demande, et la renvoie à chaque réessai.
2. L'hôtel cherche d'abord (agence, clé) : trouvée → même réservation, `deja_traitee = true`, rien n'est créé.
3. Sinon il vérifie, réserve et enregistre la clé **avec** la réservation, dans la même transaction JPA, sous
   une contrainte d'unicité (agence, clé) : un rejeu reste reconnu après redémarrage.


 
