FROM python:3.12-slim
# Pull in patched Debian packages: the base image tag lags behind security fixes (Trivy image scan, Q6).
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/*
WORKDIR /simulator
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY simulator.py .
USER 10001
CMD ["python", "-u", "simulator.py"]
