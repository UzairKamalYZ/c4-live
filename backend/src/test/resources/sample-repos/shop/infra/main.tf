resource "aws_db_instance" "orders" {
  engine = "postgres"
}

resource "aws_msk_cluster" "events" {
  cluster_name = "shop-events"
}

module "network" {
  source = "./modules/network"
}
