// Mesajlaşma ve bildirim servisleri yalnızca kendi veritabanlarına erişebilen ayrı kullanıcılarla bağlanır.
const users = [
  ['social_platform_messaging', process.env.MESSAGING_DB_USER, process.env.MESSAGING_DB_PASSWORD],
  ['social_platform_notifications', process.env.NOTIFICATION_DB_USER, process.env.NOTIFICATION_DB_PASSWORD],
]
for (const [dbName, user, pwd] of users) {
  db.getSiblingDB(dbName).createUser({ user, pwd, roles: [{ role: 'readWrite', db: dbName }] })
}
