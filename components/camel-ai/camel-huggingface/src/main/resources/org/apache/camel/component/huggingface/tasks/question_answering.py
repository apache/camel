#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

from transformers import AutoModelForQuestionAnswering, AutoTokenizer
from djl_python import Input, Output
import json
import torch
import logging

# The question-answering pipeline is gone since transformers 5, so the model is used directly. This works with both.
MAX_LENGTH = 384
MAX_ANSWER_LENGTH = 15

model = None
tokenizer = None

def find_answer(question, context):
    """The most likely part of the context. A long context is read in windows that overlap."""
    if not question.strip() or not context.strip():
        raise ValueError("The question and the text must not be empty")
    max_length = min(MAX_LENGTH, tokenizer.model_max_length)
    stride = min(128, max_length // 2)
    question_ids = tokenizer(question, add_special_tokens=False)["input_ids"]
    if len(question_ids) >= max_length - stride:
        raise ValueError("The question is too long for the model")
    encoded = tokenizer(question, context, truncation="only_second", max_length=max_length,
                        stride=min(stride, (max_length - len(question_ids)) // 2), return_overflowing_tokens=True,
                        return_offsets_mapping=True, padding=True, return_tensors="pt")
    offsets = encoded.pop("offset_mapping")
    encoded.pop("overflow_to_sample_mapping", None)
    with torch.no_grad():
        result = model(**encoded.to(model.device))

    best_score = None
    answer = ""
    for i in range(offsets.shape[0]):
        in_context = torch.tensor([part == 1 for part in encoded.sequence_ids(i)], device=result.start_logits.device)
        if not in_context.any():
            continue
        start = torch.softmax(result.start_logits[i].float().masked_fill(~in_context, float("-inf")), dim=-1)
        end = torch.softmax(result.end_logits[i].float().masked_fill(~in_context, float("-inf")), dim=-1)
        # the end is not before the start, and not too far behind it
        scores = torch.triu(start.unsqueeze(1) * end.unsqueeze(0)).tril(MAX_ANSWER_LENGTH - 1)
        score = scores.max().item()
        if best_score is None or score > best_score:
            best_score = score
            first, last = divmod(scores.argmax().item(), scores.shape[1])
            answer = context[offsets[i][first][0].item():offsets[i][last][1].item()]
    return answer.strip()

def handle(inputs: Input):
    global model, tokenizer
    try:
        if not model:
            logging.debug("Initializing model")
            model_id = %s
            revision = %s
            tokenizer = AutoTokenizer.from_pretrained(model_id, revision=revision, use_fast=True)
            model = AutoModelForQuestionAnswering.from_pretrained(model_id, revision=revision, device_map=%s)
            model.eval()
            logging.debug("Model initialized")

        if inputs.content.size() == 0:
            logging.debug("Handling warmup call - returning empty output")
            return Output()

        input_str = inputs.get_as_string("data")

        input_data = json.loads(input_str)  # {"question": "q", "context": "c"}

        outputs = Output()
        outputs.add(find_answer(input_data["question"], input_data["context"]), "data")
        return outputs

    except Exception as e:
        logging.error("Error in handle function: " + str(e))
        outputs = Output()
        outputs.add(json.dumps({"error": str(e)}), "data")
        return outputs
