# Firebase Authentication emulator, only for the integration tests (never for development or production).
# The emulator is part of firebase-tools, pinned here so the build is repeatable. The Auth emulator runs on Node
# alone (no Java). The project id must start with "demo-": the emulator then never asks for real credentials.
FROM node:22-slim

ARG FIREBASE_TOOLS_VERSION=15.38.1
RUN npm install --global --no-fund --no-audit firebase-tools@${FIREBASE_TOOLS_VERSION} \
    && npm cache clean --force

# firebase-tools writes firebase-debug.log in the working directory, so it must belong to the user that runs it.
RUN mkdir /emulator && chown node:node /emulator
WORKDIR /emulator
COPY --chown=node:node firebase.json ./

# Nothing in the emulator is persistent and it holds no secrets.
USER node
EXPOSE 9099
CMD ["firebase", "emulators:start", "--only", "auth", "--project", "demo-fixgo-it"]
