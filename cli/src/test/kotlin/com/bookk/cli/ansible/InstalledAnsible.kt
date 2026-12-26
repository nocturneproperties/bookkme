package com.bookk.cli.ansible

import com.bookk.cli.system.Programs
import io.mockk.every

internal fun Programs.installAnsible(
    version: String = "2.21.5",
    collections: List<String> = Ansible.COLLECTIONS,
) {
    every { read(listOf("ansible-playbook", "--version")) } returns
        "ansible-playbook [core $version]\n  python version = 3.14.9 (main) [Clang 21.0.0 (clang-2100)] (/ansible/python)\n"
    every { read(listOf("ansible-galaxy", "collection", "list", "--format", "json")) } returns
        collections.joinToString(prefix = "{", postfix = "}") { "\"$it\": {\"version\": \"1.0.0\"}" }
}
