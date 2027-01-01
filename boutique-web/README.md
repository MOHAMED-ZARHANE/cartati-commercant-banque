# boutique-web

La boutique de l'équipe A, en Angular 21.

Il faut Node 22. La première fois :

```powershell
npm ci
```

Ensuite :

```powershell
npm start
```

La boutique s'ouvre sur http://localhost:4200.

Les appels qui commencent par `/api` partent vers la gateway sur le port 8088 (voir `proxy.conf.json`). Il faut donc lancer la gateway sur 8088 :

```powershell
mvn -pl gateway-service spring-boot:run "-Dspring-boot.run.arguments=--server.port=8088"
```

Pour avoir les produits et payer, il faut aussi lancer Eureka et `acquirer-service` (voir le README principal).

## Pages

| Adresse | Page | Ticket |
|---|---|---|
| `/` | les produits | CFL-34 |
| `/commande/:orderId` | le paiement par carte | CFL-34 |
| `/paiement/:transactionId` | le résultat du paiement | CFL-37 |

## Style

Les couleurs, la photo des produits et la mise en page viennent de la boutique de [CartatiGigaRepo](https://github.com/AlaaBoustari/CartatiGigaRepo). La police est Geist (licence dans `public/fonts/OFL-Geist.txt`).

## Tests

```powershell
npm test -- --watch=false
```
