# cartati-commercant-banque

Dépôt de l'équipe A pour le projet CARTATI : le commerçant et sa banque.

Le socle donné par le prof :

- `discovery-service` (port 8761) : l'annuaire Eureka
- `gateway-service` (port 8080) : l'entrée, elle envoie les requêtes au bon service
- `user-service` (port 8081) : les utilisateurs et la connexion

Notre service :

- `acquirer-service` (port 8070) : la boutique. Il crée le `transactionId` et envoie les paiements au switch de l'équipe B

## Lancer le projet

Il faut Java 21, Maven et Docker.

D'abord copier `.env.example` en `.env` et mettre des mots de passe dedans. Ce fichier ne doit pas être commité.

Ensuite lancer la base :

```powershell
docker compose up -d
```

Puis ouvrir un terminal par service, en commençant par Eureka :

```powershell
mvn -pl discovery-service spring-boot:run
```

Pour `user-service`, il faut charger le `.env` avant, sinon il n'a pas le mot de passe de la base :

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Z_]+=' } | ForEach-Object { $n,$v = $_ -split '=',2; Set-Item "env:$n" $v }
mvn -pl user-service spring-boot:run
```

Pareil pour `acquirer-service`, avec le `.env` chargé :

```powershell
mvn -pl acquirer-service spring-boot:run
```

Il appelle le switch sur http://localhost:8090. Si le switch est éteint, les paiements restent `EN_ATTENTE`, c'est normal. Le service cherche leur résultat tout seul, et les annule si le switch ne les a jamais reçus. Il ne renvoie jamais un paiement.

Et la gateway :

```powershell
mvn -pl gateway-service spring-boot:run
```

Après 30 secondes environ, on doit voir `USER-SERVICE`, `ACQUIRER-SERVICE` et `GATEWAY-SERVICE` sur http://localhost:8761.

Si le port 8080 est déjà pris (chez moi c'est Oracle), on lance la gateway sur un autre port :

```powershell
mvn -pl gateway-service spring-boot:run "-Dspring-boot.run.arguments=--server.port=8088"
```

## Tests

```powershell
mvn -B clean verify
```

Pas besoin de Docker pour ça, les tests ont leur propre base en mémoire. GitHub lance la même commande à chaque pull request.

## Déploiement

Quand une pull request est fusionnée dans `main` et que les tests sont verts :

1. GitHub met le service testé dans une image Docker et la publie sur `ghcr.io/mohamed-zarhane/cartati-acquirer-service`, avec le numéro du commit comme version.
2. GitHub prévient Render, qui lance la nouvelle version du service.
3. GitHub prévient aussi Render pour la boutique, qui est reconstruite.

Si un test est rouge, rien n'est publié et le site garde l'ancienne version.

Tout ce que Render doit créer est dans `render.yaml` : la base, le service et la boutique. Les mots de passe n'y sont pas, c'est Render qui les crée.

GitHub prévient Render avec deux liens secrets, rangés dans les secrets du dépôt : `RENDER_DEPLOY_HOOK` pour le service et `RENDER_DEPLOY_HOOK_BOUTIQUE` pour la boutique.

| Variable | Rôle |
|---|---|
| `PORT` | le port du service, 8070 par défaut |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | la base PostgreSQL |
| `EUREKA_CLIENT_ENABLED` | `false` sur Render, il n'y a pas d'Eureka |
| `SWITCH_URL` | l'adresse du switch de l'équipe B |
| `OTP_PAGE_URL` | la page de la banque C pour le code OTP |

Ce sont les mêmes variables ailleurs, par exemple sur AWS : l'image ne change pas.

L'offre gratuite de Render endort le service après 15 minutes sans visite. Avant une démo, ouvrir `/actuator/health` et attendre `UP`.
