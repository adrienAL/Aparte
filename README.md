# Aparté

Application Android de notes personnelles, en forme de conversation avec soi-même. Version 1.1.0.

## Ce qu'elle fait

- **Page d'accueil à composer** avec des zones : messages épinglés, liste des conversations, ou une conversation toujours affichée (« fil ouvert »). Les zones se déplacent et se redimensionnent.
- **Messages** : texte, photos, fichiers, notes vocales, liens cliquables, réponses, tâches à cocher, messages épinglés.
- **Rappels et messages planifiés** : notification, e-mail envoyé depuis son propre compte Gmail, ou les deux.
- **Réglages** : thème clair ou sombre, couleurs, taille du texte, actions des glissements.
- **Sauvegarde** : export et restauration dans un fichier zip.

Les notes restent sur le téléphone. L'accès à Internet ne sert qu'à envoyer les rappels par Gmail.

## Compiler

Il faut Android 10 (API 29) ou plus récent sur le téléphone.

Le plus simple est d'ouvrir le dossier dans Android Studio, puis de lancer l'appli. En ligne de commande, avec le JDK 17, le SDK Android 35 et Gradle 8.9 (le dépôt ne contient pas le wrapper Gradle) :

```bash
gradle assembleDebug          # APK dans app/build/outputs/apk/debug/
gradle testDebugUnitTest      # tests unitaires
gradle connectedDebugAndroidTest   # tests sur émulateur ou téléphone branché
```

Les tests sur appareil **effacent les notes** de l'appli installée : lance-les sur un émulateur.

La première compilation télécharge les polices depuis le dépôt Google Fonts, avec vérification de leur empreinte.

### APK signé

Un APK release n'est signé que si ces quatre variables d'environnement sont définies : `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` et `ANDROID_KEY_PASSWORD`. Aucune clé n'est fournie dans ce dépôt. Android refuse d'installer un APK par-dessus une version signée avec une autre clé : il faut d'abord exporter ses notes et désinstaller l'ancienne.

## Organisation du code

Kotlin, Jetpack Compose et Material 3, dans `app/src/main/java/fr/adrien/aparte/` :

| Dossier | Rôle |
|---|---|
| `logic/` | Modèle et fonctions pures, testées sans Android : messages, zones, dates, liens, e-mail, sauvegarde |
| `data/` | Enregistrement en JSON, pièces jointes, micro et lecture |
| `remind/` | Alarme de la prochaine échéance et notifications |
| `mail/` | Compte Gmail chiffré et envoi en arrière-plan |
| `ui/` | Écrans, animations et thème |

Les tests unitaires sont dans `app/src/test`, les parcours sur émulateur dans `app/src/androidTest`, et le faux serveur d'e-mail commun aux deux dans `app/src/sharedTest`.

## Polices

Bricolage Grotesque et Onest, sous licence SIL Open Font License. Les textes des licences sont dans `app/src/main/assets`.
