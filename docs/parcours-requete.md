# Parcours d'une requête

Exemple suivi : un utilisateur déjà connecté demande son profil avec `GET /api/users/me`.

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant E as Eureka
    participant U as user-service
    participant B as PostgreSQL
    U->>E: je suis disponible sur 8081
    G->>E: donne-moi la liste des services
    C->>G: GET /api/users/me (X-User-Id)
    G->>U: même requête + X-Correlation-Id
    U->>B: cherche l'utilisateur
    B-->>U: ligne de la table users
    U-->>G: 200 + profil en JSON
    G-->>C: 200 + profil en JSON
```

## Étape par étape

1. **Le client** envoie la requête à la gateway. Il ne connaît pas l'adresse de `user-service`.
2. **La gateway** passe d'abord dans `CorrelationIdFilter`. Ce filtre ajoute l'en-tête `X-Correlation-Id`, un numéro qui permet de retrouver la requête dans les logs de tous les services.
3. Elle regarde ensuite ses routes dans `application.yml`. Le chemin `/api/users/**` correspond à `lb://user-service`.
4. `lb://` veut dire que l'adresse vient d'**Eureka**. Si `user-service` tourne en plusieurs exemplaires, la gateway répartit les requêtes.
5. Dans **user-service**, `UserController.me()` reçoit la requête. Il demande à `CurrentUserProvider` qui est l'appelant.
6. `CurrentUserProvider` lit `X-User-Id`, cherche l'utilisateur en base et vérifie que le compte n'est pas bloqué et que le mot de passe provisoire a été changé.
7. `UserService.findById()` lit l'utilisateur avec `UserRepository`, qui parle à **PostgreSQL**.
8. `UserMapper` transforme l'entité `User` en `UserResponse`. Le hash du mot de passe n'est donc jamais renvoyé.
9. La réponse fait le chemin inverse jusqu'au client.

## Quand ça se passe mal

`GlobalExceptionHandler` transforme les exceptions en réponse JSON avec un champ `code`.

| Cas | Réponse |
|---|---|
| Pas d'en-tête `X-User-Id`, ou id inconnu | 401 `UNAUTHENTICATED` |
| Compte bloqué | 403 `ACCOUNT_BLOCKED` |
| Mot de passe provisoire pas encore changé | 403 `PASSWORD_CHANGE_REQUIRED` |
| Rôle insuffisant | 403 `FORBIDDEN_OPERATION` |

## Pourquoi X-User-Id n'est pas sûr

L'en-tête est écrit par l'appelant lui-même et le serveur le croit. Il n'y a aucune preuve que la personne s'est connectée.

Nous l'avons essayé en local, sur une base de test, avec seulement l'id de l'administrateur :

| Requête | Résultat |
|---|---|
| `GET /api/users/me` sans en-tête | 401 |
| `GET /api/users/me` avec l'id de l'admin | 200, profil de l'admin |
| `POST /api/users` avec l'id de l'admin, rôle `ADMIN` | 201, un nouvel administrateur est créé |

À aucun moment on ne nous a demandé un mot de passe. L'id est un UUID, donc difficile à deviner, mais ce n'est pas un secret : il est renvoyé à la connexion, il est dans la liste des utilisateurs et dans les logs.

Autre problème : `user-service` répond aussi directement sur le port 8081. On peut donc l'appeler sans passer par la gateway.

## La solution

À la connexion, le serveur donnera un jeton **JWT** signé, avec l'id, le rôle et une date d'expiration. Le client l'enverra dans `Authorization: Bearer ...`. Si quelqu'un change le rôle dans le jeton, la signature ne correspond plus et la requête est refusée. Chaque service devra vérifier le jeton, pas seulement la gateway.
