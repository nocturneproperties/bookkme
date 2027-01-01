CREATE DATABASE IF NOT EXISTS `authorization`;
CREATE DATABASE IF NOT EXISTS `user`;
CREATE DATABASE IF NOT EXISTS `business`;
CREATE DATABASE IF NOT EXISTS `appointments`;
CREATE DATABASE IF NOT EXISTS `notifications`;
CREATE DATABASE IF NOT EXISTS `billing`;

GRANT ALL PRIVILEGES ON `authorization`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `user`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `business`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `appointments`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `notifications`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `billing`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `user_short_retention`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `business_short_retention`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `appointments_short_retention`.* TO 'bookkme'@'%';
GRANT ALL PRIVILEGES ON `notifications_short_retention`.* TO 'bookkme'@'%';

FLUSH PRIVILEGES;
