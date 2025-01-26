# project09

Spring AI with Ollama

### Version

Check version

```bash
$java --version
openjdk 21
```

### Ollama

Download and install ollama
[https://ollama.com/](https://ollama.com/)

Run the model

```bash
ollama run llama3
```

### Ollama (Docker)

Start the ollama container

```bash
docker run -d -v ollama:/root/.ollama -p 11434:11434 --name ollama ollama/ollama
```

Configure

```bash
openssl s_client -showcerts -connect registry.ollama.ai:443 </dev/null | openssl x509 -outform PEM > ollama-registry.crt
openssl s_client -showcerts -connect developers.cloudflare.com:443 </dev/null | openssl x509 -outform PEM > cloudflare.crt
openssl s_client -showcerts -connect r2.cloudflarestorage.com:443 </dev/null | openssl x509 -outform PEM > cloudflarestorage.crt

docker cp ollama-registry.crt ollama:/etc/ssl/certs//ollama-registry.crt
docker cp cloudflare.crt ollama:/etc/ssl/certs//cloudflare.crt
docker cp cloudflarestorage.crt ollama:/etc/ssl/certs/cloudflarestorage.crt

docker exec -it ollama bash
update-ca-certificates
apt-get update && apt-get install -y ca-certificates
exit
docker restart ollama
```

Run llama3 model in ollama

Model: Meta Llama 3 (4.7 GB size)

```bash
docker exec -it ollama ollama run llama3
```

Model: Meta Llama 3 70B (40 GB size)

```bash
docker exec -it ollama ollama run llama3:70b
```

Model: llama3.3 70B model (43 GB size)

```bash
docker exec -it ollama ollama run llama3.3
```