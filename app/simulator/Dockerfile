FROM python:3.12-alpine
# Alpine base: no util-linux, minimal attack surface; apk upgrade pulls patched packages the tag lags behind (Trivy image scan, Q6).
RUN apk upgrade --no-cache
WORKDIR /simulator
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY simulator.py .
USER 10001
CMD ["python", "-u", "simulator.py"]
