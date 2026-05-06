# CPU 训练镜像（避免本机 Windows 上 PyTorch DLL 问题时使用）
# 构建：在 herb_review_system 目录执行
#   docker build -f local_herb_classifier/Dockerfile -t herb-classifier-train .
# 运行（将本机图片目录挂到 /data，输出挂到 /out）：
#   docker run --rm -v "E:/Other/Work/Image/HerbImage:/data:ro" -v "E:/Other/Work/ChatGLM3/ChatGLM3-main/herb_review_system/local_herb_classifier/runs:/out" herb-classifier-train --data_root /data --out_dir /out/run1 --epochs 80 --batch_size 16 --workers 4
FROM pytorch/pytorch:2.4.1-cpu
WORKDIR /app
COPY local_herb_classifier/train_herb_classifier.py /app/train_herb_classifier.py
COPY local_herb_classifier/infer_herb_classifier.py /app/infer_herb_classifier.py
ENV PYTHONUNBUFFERED=1
ENTRYPOINT ["python", "/app/train_herb_classifier.py"]
