.PHONY: syntax lint

syntax:
	ansible-playbook playbooks/site.yml --syntax-check
	ansible-playbook playbooks/deploy.yml --syntax-check
	ansible-playbook playbooks/deploy-site.yml --syntax-check
	ansible-playbook playbooks/deploy-webapp.yml --syntax-check
	ansible-playbook playbooks/fetch-backups.yml --syntax-check

lint:
	ansible-lint playbooks roles
