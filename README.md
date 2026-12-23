# cartati-commercant-banque

Dépôt de l'équipe A pour le projet CARTATI : le commerçant et sa banque.

Pour l'instant il y a surtout le socle donné par le prof :

- `discovery-service` (port 8761) : l'annuaire Eureka
- `gateway-service` (port 8080) : l'entrée, elle envoie les requêtes au bon service
- `user-service` (port 8081) : les utilisateurs et la connexion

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

Et la gateway :

```powershell
mvn -pl gateway-service spring-boot:run
```

Après 30 secondes environ, on doit voir `USER-SERVICE` et `GATEWAY-SERVICE` sur http://localhost:8761.

Si le port 8080 est déjà pris (chez moi c'est Oracle), on lance la gateway sur un autre port :

```powershell
mvn -pl gateway-service spring-boot:run "-Dspring-boot.run.arguments=--server.port=8088"
```

## Tests

```powershell
mvn -B clean verify
```

Pas besoin de Docker pour ça, les tests ont leur propre base en mémoire. GitHub lance la même commande à chaque pull request.
