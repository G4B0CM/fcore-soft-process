#!/usr/bin/env bash
# Rama contra la que se comparan los issues nuevos según GitFlow:
#   feature/*, bug-fix/*, refactor/*  -> dev
#   dev, main                         -> main
case "${CIRCLE_BRANCH:-}" in
  main|dev) echo main ;;
  *)        echo dev ;;
esac
