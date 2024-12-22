# project09

Spring API with Ollama

### Version

Check version

```bash
$java --version
openjdk 21
```

### Ollama

Start the ollama container

```bash
docker run -d -v ollama:/root/.ollama -p 11434:11434 --name ollama ollama/ollama
```

Run llama3 model in ollama

```bash
openssl s_client -showcerts -connect registry.ollama.ai:443 </dev/null | openssl x509 -outform PEM > ollama-registry.crt

echo | openssl s_client -showcerts -connect developers.cloudflare.com:443 2>/dev/null | openssl x509 -outform PEM > cloudflare.crt

docker cp ollama.crt ollama:/usr/local/share/ca-certificates/ollama-registry.crt
docker cp cloudflare.crt ollama:/usr/local/share/ca-certificates/cloudflare.crt

docker exec -it ollama bash
update-ca-certificates
exit

docker restart ollama

docker exec -it ollama ollama run llama3
```