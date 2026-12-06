# QORIVA — Android MVP

Application Android native Kotlin/Java, conçue pour Android 10 (API 29) et supérieur et compilable comme projet Android Gradle dans CodeAssist.

## Fonctionnalités incluses

- Connexion OpenRouter par navigateur avec flux OAuth PKCE et retour `qoriva://oauth/callback`.
- Stockage de la clé via Android Keystore (`SecureKeyStore`).
- Catalogue OpenRouter et filtrage strict des modèles gratuits (`:free` et prix prompt/completion à zéro).
- Option explicite pour autoriser les modèles payants ; la clé personnelle OpenRouter peut être saisie dans les paramètres.
- Trois modes : Simple, Multi-Agent et Expert.
- Multi-Agent : choix de groupes 1–2, 3–5 ou 6–8 ; réponses individuelles conservées et synthèse affichée en premier ; bouton pour consulter les réponses initiales.
- Skills intégrés (développement, recherche, rédaction) et création de skills personnalisés.
- Historique local SQLite ; mémoire de conversation désactivée par défaut et activable dans les paramètres.
- Consultation de l'usage/limite OpenRouter et notifications de seuil quand l'API fournit ces informations.
- Interface française, nom QORIVA et identité visuelle sombre minimaliste.

## Stack

- Kotlin + Android SDK.
- Android Gradle Plugin et plugin Kotlin fournis par l'environnement CodeAssist.
- `HttpURLConnection` et `org.json` pour les appels réseau.
- Android Keystore via `SecureKeyStore`.
- SQLite via `SQLiteOpenHelper`.
- `SharedPreferences` pour les préférences locales.

## Configuration et compilation dans CodeAssist

1. Extraire l'archive.
2. Ouvrir le dossier `Qoriva` (celui qui contient `settings.gradle`) dans CodeAssist.
3. Laisser CodeAssist synchroniser le projet Gradle.
4. Vérifier que le SDK Android 35 est disponible dans l'IDE.
5. Lancer la tâche `:app:assembleDebug` ou utiliser Run.
6. Installer l'APK généré par CodeAssist.

`minSdk 29` signifie Android 10 minimum. Le projet utilise Java 17 et `compileSdk 35`.

## Connexion OpenRouter

Au premier lancement, appuyer sur **Connecter OpenRouter**, autoriser la connexion dans le navigateur puis revenir dans l'application. QORIVA échange le code OAuth contre une clé API, puis la stocke localement avec `SecureKeyStore`.

La clé API est un secret : ne jamais la placer dans le code source, dans Git ou dans une capture d'écran. La clé personnelle saisie dans Paramètres remplace la clé active sur cet appareil. Pour retrouver la clé issue de l'autorisation OAuth, déconnecter puis refaire le flux de connexion.

## Politique de modèles

Par défaut, seuls les modèles dont l'identifiant se termine par `:free` et dont les tarifs prompt et completion sont nuls sont proposés. L'interrupteur **Autoriser les modèles payants** est désactivé par défaut. Son activation est explicite et peut entraîner une facturation selon la clé et le compte OpenRouter. QORIVA ne promet pas un quota illimité : les fournisseurs peuvent appliquer des limites, files d'attente et changements de disponibilité.

## Modes

- **Simple** : un modèle sélectionné répond directement.
- **Multi-Agent** : plusieurs modèles répondent séparément ; un modèle de synthèse fusionne ensuite leurs propositions. La synthèse est affichée en premier, les réponses initiales sont consultables via le bouton dédié.
- **Expert** : orchestration multi-agent avec davantage de rôles de vérification et une synthèse finale. Le nombre effectif d'agents est limité à cinq dans ce MVP.

Les appels sont exécutés séquentiellement dans cette première version afin de limiter les pics de requêtes et faciliter le diagnostic. L'interface propose les plages 1–2, 3–5 et 6–8 ; le moteur Expert est plafonné à cinq agents pour éviter une explosion de consommation.

## Données et confidentialité

Les conversations sont enregistrées localement dans SQLite. La mémoire persistante est désactivée par défaut ; lorsqu'elle est activée, les derniers messages du fil sont réutilisés comme contexte. Les clés API sont stockées séparément dans Android Keystore. Aucun serveur QORIVA ni synchronisation cloud n'est implémenté dans cette version.

## Limites connues de cette livraison

- Les modèles sont ceux exposés par le catalogue OpenRouter au moment du rafraîchissement ; les statuts gratuits et limites peuvent changer.
- Les notifications de quota dépendent des champs d'usage/limite renvoyés par OpenRouter et sont vérifiées pendant l'utilisation de l'application ; il n'y a pas de tâche de surveillance permanente en arrière-plan.
- La sélection et l'envoi de pièces jointes (images/fichiers), la vision, l'import de skills depuis fichiers, la recherche web, l'édition de code dans l'app et la voix ne sont pas encore implémentés. Les raccourcis d'accueil ne sont que des aides à la rédaction.
- Le bouton de clé personnelle accepte une clé OpenRouter ; les clés d'autres fournisseurs ne sont pas encore prises en charge.
- L'authentification OpenRouter est une autorisation fournisseur, pas une connexion Google QORIVA indépendante.
- Aucune garantie d'absence de coût si l'utilisateur active les modèles payants ou utilise une clé personnelle avec facturation.

## Architecture

```text
MainActivity
 ├── OpenRouterClient  -> OpenRouter REST API
 ├── SecureKeyStore    -> Android Keystore
 ├── LocalStore        -> SQLite (chats, messages, skills)
 └── SharedPreferences -> mode, mémoire, filtres et seuils
```

## Sécurité

- HTTPS pour les appels réseau.
- OAuth avec `state` et PKCE (S256).
- Vérification du callback et de l'état avant échange du code.
- Clé API conservée dans Android Keystore ; aucune clé en dur dans le dépôt.
- `allowBackup=false` dans le manifeste.
- Le mode gratuit est le comportement par défaut ; l'accès aux modèles payants exige un interrupteur explicite.

## `.env.example`

Aucune variable `.env` n'est requise : l'application Android ne lit pas de fichier `.env`. La configuration sensible est fournie au runtime par OpenRouter et conservée dans Android Keystore. Ne crée pas de fichier contenant une vraie clé.

## Gouvernance de contribution

- Conserver `minSdk 29`.
- Ne jamais committer de clé API, jeton OAuth, fichier de signature ou `local.properties`.
- Garder les appels réseau hors du thread UI.
- Préserver le filtrage gratuit par défaut et l'activation explicite des modèles payants.
- Tester la connexion OAuth, le chargement du catalogue, les trois modes, l'activation/désactivation de mémoire et la déconnexion avant chaque livraison.
- Documenter toute nouvelle permission Android et toute donnée persistée localement.
