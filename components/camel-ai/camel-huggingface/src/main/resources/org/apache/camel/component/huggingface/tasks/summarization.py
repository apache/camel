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

from transformers import AutoModelForSeq2SeqLM, AutoTokenizer
from djl_python import Input, Output
import json
import torch
import logging

# The summarization pipeline is gone since transformers 5, so the model is used directly. This works with both.
model = None
tokenizer = None
prefix = ''
settings = {}

def handle(inputs: Input):
    global model, tokenizer, prefix, settings
    try:
        if not model:
            logging.debug("Initializing model")
            model_id = %s
            revision = %s
            tokenizer = AutoTokenizer.from_pretrained(model_id, revision=revision)
            model = AutoModelForSeq2SeqLM.from_pretrained(model_id, revision=revision, device_map=%s)
            model.eval()
            # what the model itself wants for this task, such as the prefix "summarize: " of T5
            task_params = getattr(model.config, 'task_specific_params', None) or {}
            settings = dict(task_params.get('summarization') or {})
            prefix = settings.pop('prefix', None) or getattr(model.config, 'prefix', None) or ''
            settings.pop('max_length', None)
            logging.debug("Model initialized")

        if inputs.content.size() == 0:
            logging.debug("Handling warmup call - returning empty output")
            return Output()
        input_str = inputs.get_as_string("data")
        torch.manual_seed(42)
        kwargs = {
            **settings,
            'min_length': %d,
            'max_new_tokens': %d,
            'do_sample': %s,
            'temperature': %f
        }
        encoded = tokenizer(prefix + input_str, return_tensors='pt').to(model.device)
        with torch.no_grad():
            result = model.generate(input_ids=encoded['input_ids'], attention_mask=encoded['attention_mask'], **kwargs)
        summary = tokenizer.decode(result[0], skip_special_tokens=True,
                                   clean_up_tokenization_spaces=False).strip()

        outputs = Output()
        outputs.add(summary, "data")
        return outputs

    except Exception as e:
        logging.error("Error in handle function: " + str(e))
        outputs = Output()
        outputs.add(json.dumps({"error": str(e)}), "data")
        return outputs
