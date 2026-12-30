"""Add an account to platform_account without modifying any existing account."""
import argparse
import base64
import getpass
import hashlib
import os
import re
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("username")
    parser.add_argument("role", choices=["admin", "scene_operator", "commander", "viewer"])
    options = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", options.username):
        parser.error("Invalid username")
    password = getpass.getpass("New password (12-128 characters): ")
    if not 12 <= len(password) <= 128 or password != getpass.getpass("Confirm password: "):
        parser.error("Invalid password or passwords do not match")
    settings = Path(__file__).resolve().parents[1] / "src/main/resources/application.yml"
    datasource = settings.read_text(encoding="utf-8").split("\n  datasource:", 1)[1]
    host, port, database = re.search(r"jdbc:mysql://([^:/]+):(\d+)/([\w-]+)", datasource).groups()
    user = re.search(r"(?m)^    username:\s*(\S+)", datasource)[1].strip("'\"")
    db_password = re.search(r"(?m)^    password:\s*(\S+)", datasource)[1].strip("'\"")
    salt = os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, 600000)
    stored = ":".join(base64.b64encode(value).decode("ascii") for value in (salt, digest))
    sql = ("INSERT INTO platform_account (username,password_hash,role) "
           "VALUES ('{}','{}','{}');").format(options.username, stored, options.role)
    subprocess.run(["mysql", "--no-defaults", "--host", host, "--port", port,
                    "--user", user, "--database", database], input=sql.encode("ascii"),
                   env=dict(os.environ, MYSQL_PWD=db_password), check=True)
    print("Account created:", options.username, "(", options.role, ")")


if __name__ == "__main__":
    main()
