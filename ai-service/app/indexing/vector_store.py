import chromadb


class VectorStore:
    def __init__(self, config):
        self.config = config
        self._client = None

    @property
    def client(self):
        if self._client is None:
            c = self.config
            self._client = chromadb.HttpClient(host=c["host"], port=c["port"], ssl=c["ssl"])
        return self._client

    @staticmethod
    def name(build_id, attempt):
        return "lw-" + build_id.replace("-", "") + "-" + str(attempt)

    def write(self, build, attempt, chunks, vectors):
        collection = self.client.get_or_create_collection(
            name=self.name(build, attempt), embedding_function=None,
            configuration={"hnsw": {"space": "cosine"}})
        collection.upsert(ids=[c["chunkId"] for c in chunks], embeddings=vectors,
                          metadatas=[{"parentId": c["parentId"], "buildId": build,
                                      "attempt": attempt} for c in chunks])

    def query(self, build, attempt, vector, count):
        collection = self.client.get_collection(self.name(build, attempt), embedding_function=None)
        count = min(count, collection.count())
        if not count:
            return []
        response = collection.query(query_embeddings=[vector], n_results=count, include=["distances"])
        return [{"chunkId": chunk, "distance": distance, "buildId": build, "attempt": attempt}
                for chunk, distance in zip(response["ids"][0], response["distances"][0])]

    def delete(self, build, attempt):
        try:
            self.client.delete_collection(self.name(build, attempt))
        except chromadb.errors.NotFoundError:
            pass
